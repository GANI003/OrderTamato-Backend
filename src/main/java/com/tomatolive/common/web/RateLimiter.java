package com.tomatolive.common.web;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** In-memory token buckets (one deployable). A bucket of N tokens refills at N per minute. */
@Component
public class RateLimiter {

    private static final long IDLE_EVICT_NANOS = TimeUnit.MINUTES.toNanos(10);

    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public boolean tryAcquire(String key, int perMinute) {
        return buckets.computeIfAbsent(key, k -> new Bucket(perMinute)).tryConsume();
    }

    @Scheduled(fixedDelay = 300_000)
    public void evictIdle() {
        long now = System.nanoTime();
        buckets.entrySet().removeIf(e -> now - e.getValue().lastUsed() > IDLE_EVICT_NANOS);
    }

    static final class Bucket {
        private final double capacity;
        private final double refillPerNano;
        private double tokens;
        private long lastRefill;
        private volatile long lastUsed;

        Bucket(int perMinute) {
            this.capacity = perMinute;
            this.refillPerNano = perMinute / (double) TimeUnit.MINUTES.toNanos(1);
            this.tokens = perMinute;
            this.lastRefill = System.nanoTime();
            this.lastUsed = lastRefill;
        }

        synchronized boolean tryConsume() {
            long now = System.nanoTime();
            tokens = Math.min(capacity, tokens + (now - lastRefill) * refillPerNano);
            lastRefill = now;
            lastUsed = now;
            if (tokens >= 1) {
                tokens -= 1;
                return true;
            }
            return false;
        }

        long lastUsed() {
            return lastUsed;
        }
    }
}
