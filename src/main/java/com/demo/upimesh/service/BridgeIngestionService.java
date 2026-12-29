package com.demo.upimesh.service;

import com.demo.upimesh.crypto.HybridCryptoService;
import com.demo.upimesh.model.MeshPacket;
import com.demo.upimesh.model.PaymentInstruction;
import com.demo.upimesh.model.Transaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class BridgeIngestionService {
    private static final Logger log = LoggerFactory.getLogger(BridgeIngestionService.class);
    private final HybridCryptoService crypto;
    private final IdempotencyService idempotency;
    private final SettlementService settlement;
    private final long maxAgeSeconds;

    public BridgeIngestionService(HybridCryptoService crypto, IdempotencyService idempotency,
                                  SettlementService settlement,
                                  @Value("${upi.mesh.packet-max-age-seconds:86400}") long maxAgeSeconds) {
        this.crypto = crypto;
        this.idempotency = idempotency;
        this.settlement = settlement;
        this.maxAgeSeconds = maxAgeSeconds;
    }

    public IngestResult ingest(MeshPacket packet, String bridgeNodeId, int hopCount) {
        if (bridgeNodeId == null || !bridgeNodeId.matches("[a-zA-Z0-9_.-]{1,64}") || hopCount < 0) {
            return IngestResult.invalid(null, "invalid_bridge_metadata");
        }

        String hash;
        PaymentInstruction payment;
        try {
            hash = crypto.hashCiphertext(packet.getCiphertext());
            payment = crypto.decrypt(packet.getCiphertext());
        } catch (Exception e) {
            return IngestResult.invalid(null, "decryption_failed");
        }
        if (!valid(payment)) {
            return IngestResult.invalid(hash, "invalid_payment");
        }

        // Only trust the timestamp inside the encrypted payload, never the relay metadata.
        Instant created = Instant.ofEpochMilli(payment.getSignedAt());
        Instant now = Instant.now();
        if (created.isBefore(now.minusSeconds(maxAgeSeconds))) {
            return IngestResult.invalid(hash, "stale_packet");
        }
        if (created.isAfter(now.plusSeconds(300))) {
            return IngestResult.invalid(hash, "future_dated");
        }

        if (!idempotency.claim(hash)) {
            return IngestResult.duplicate(hash);
        }
        try {
            var result = settlement.settle(payment, hash, bridgeNodeId, hopCount);
            if (result.isEmpty()) return IngestResult.duplicate(hash);
            Transaction tx = result.get();
            String reason = tx.getStatus() == Transaction.Status.REJECTED ? "insufficient_funds" : null;
            return new IngestResult(tx.getStatus().name(), hash, reason, tx.getId());
        } catch (IllegalArgumentException e) {
            idempotency.release(hash);
            return IngestResult.invalid(hash, "unknown_account");
        } catch (RuntimeException e) {
            idempotency.release(hash);
            log.error("Settlement failed for {}", hash, e);
            return new IngestResult("RETRY", hash, "settlement_failed", null);
        }
    }

    private boolean valid(PaymentInstruction p) {
        return p != null && p.getSenderVpa() != null && !p.getSenderVpa().isBlank()
                && p.getReceiverVpa() != null && !p.getReceiverVpa().isBlank()
                && !p.getSenderVpa().equals(p.getReceiverVpa())
                && p.getSignedAt() != null
                && p.getNonce() != null && !p.getNonce().isBlank() && p.getNonce().length() <= 64
                && p.getAmount() != null && p.getAmount().signum() > 0
                && p.getAmount().scale() <= 2 && p.getAmount().precision() - p.getAmount().scale() <= 15;
    }

    public record IngestResult(String outcome, String packetHash, String reason, Long transactionId) {
        public static IngestResult duplicate(String hash) {
            return new IngestResult("DUPLICATE_DROPPED", hash, null, null);
        }
        public static IngestResult invalid(String hash, String reason) {
            return new IngestResult("INVALID", hash, reason, null);
        }
    }
}
