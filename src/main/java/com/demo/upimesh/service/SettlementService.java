package com.demo.upimesh.service;

import com.demo.upimesh.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Service
public class SettlementService {

    private final AccountRepository accounts;
    private final TransactionRepository transactions;

    public SettlementService(AccountRepository accounts, TransactionRepository transactions) {
        this.accounts = accounts;
        this.transactions = transactions;
    }

    /** Empty means this delivery or sender intent already has a ledger decision. */
    @Transactional
    public Optional<Transaction> settle(PaymentInstruction instruction, String hash,
                                        String bridgeNodeId, int hopCount) {
        String from = instruction.getSenderVpa();
        String to = instruction.getReceiverVpa();
        // Lock in the same order for A -> B and B -> A. Multiple different
        // payments in one parallel bridge flush can touch the same account.
        boolean senderFirst = from.compareTo(to) < 0;
        Account first = lock(senderFirst ? from : to);
        Account second = lock(senderFirst ? to : from);
        Account sender = senderFirst ? first : second;
        Account receiver = senderFirst ? second : first;

        if (transactions.existsByPacketHashOrSenderVpaAndNonce(hash, from, instruction.getNonce())) {
            return Optional.empty();
        }

        Transaction tx = new Transaction();
        tx.setPacketHash(hash);
        tx.setNonce(instruction.getNonce());
        tx.setSenderVpa(from);
        tx.setReceiverVpa(to);
        tx.setAmount(instruction.getAmount());
        tx.setSignedAt(Instant.ofEpochMilli(instruction.getSignedAt()));
        tx.setSettledAt(Instant.now());
        tx.setBridgeNodeId(bridgeNodeId);
        tx.setHopCount(hopCount);

        if (sender.getBalance().compareTo(tx.getAmount()) < 0) {
            tx.setStatus(Transaction.Status.REJECTED);
        } else {
            // Both managed entities and the ledger row commit together.
            sender.setBalance(sender.getBalance().subtract(tx.getAmount()));
            receiver.setBalance(receiver.getBalance().add(tx.getAmount()));
            tx.setStatus(Transaction.Status.SETTLED);
        }
        return Optional.of(transactions.save(tx));
    }

    private Account lock(String vpa) {
        return accounts.findByVpa(vpa).orElseThrow(() -> new IllegalArgumentException("unknown_account"));
    }
}
