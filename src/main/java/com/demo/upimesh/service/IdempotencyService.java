package com.demo.upimesh.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** Atomic, single-process delivery claims. SQL uniqueness outlives the cache. */
@Service
public class IdempotencyService {

    private final Map<String, Instant> seen = new ConcurrentHashMap<>();

    @Value("${upi.mesh.idempotency-ttl-seconds:86400}")
    private long ttlSeconds;

    /*
     * Try to claim a hash. Returns true if this caller is the first; false if
     * someone else already claimed it (i.e. the packet is a duplicate).
     */
    public boolean claim(String packetHash) {
        Instant now = Instant.now();
        AtomicBoolean claimed = new AtomicBoolean();
        seen.compute(packetHash, (key, previous) -> {
            if (previous != null && previous.plusSeconds(ttlSeconds).isAfter(now)) {
                return previous;
            }
            claimed.set(true);
            return now;
        });
        return claimed.get();
    }

    public void release(String packetHash) {
        seen.remove(packetHash);
    }

    public int size() {
        return seen.size();
    }

    /** Periodically evict entries past their TTL so the map doesn't grow forever. */
    @Scheduled(fixedDelay = 60_000)
    public void evictExpired() {
        Instant cutoff = Instant.now().minusSeconds(ttlSeconds);
        seen.entrySet().removeIf(e -> e.getValue().isBefore(cutoff));
    }

    /* Test/demo helper. */
    public void clear() {
        seen.clear();
    }
}
