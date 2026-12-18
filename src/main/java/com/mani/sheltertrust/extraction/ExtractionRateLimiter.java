package com.mani.sheltertrust.extraction;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Component
final class ExtractionRateLimiter {
    private static final long WINDOW = TimeUnit.MINUTES.toNanos(1);
    private final int perUser;
    private final int totalLimit;
    private final Semaphore inFlight;
    private final Map<UUID, Integer> users = new HashMap<>();
    private long started = System.nanoTime();
    private int total;

    ExtractionRateLimiter(@Value("${sheltertrust.ai.requests-per-user}") int perUser,
                          @Value("${sheltertrust.ai.requests-per-instance}") int totalLimit,
                          @Value("${sheltertrust.ai.concurrent-requests}") int concurrent) {
        if (perUser < 1 || totalLimit < perUser || totalLimit > 10000 || concurrent < 1 || concurrent > 100) {
            throw new IllegalArgumentException("AI limits require 1 <= per-user <= instance <= 10000 and 1–100 concurrent calls");
        }
        this.perUser = perUser;
        this.totalLimit = totalLimit;
        this.inFlight = new Semaphore(concurrent);
    }

    <T> T call(UUID actor, Supplier<T> action) {
        if (!inFlight.tryAcquire()) {
            throw limited(1);
        }
        try {
            reserve(actor);
            return action.get();
        } finally {
            inFlight.release();
        }
    }

    private synchronized void reserve(UUID actor) {
        long now = System.nanoTime();
        long elapsed = now - started;
        if (elapsed >= WINDOW) {
            started = now;
            elapsed = 0;
            users.clear();
            total = 0;
        }
        int attempts = users.getOrDefault(actor, 0);
        if (attempts >= perUser || total >= totalLimit) {
            throw limited(TimeUnit.NANOSECONDS.toSeconds(WINDOW - elapsed - 1) + 1);
        }
        // The total call budget also bounds the number of unique user entries.
        users.put(actor, attempts + 1);
        total++;
    }

    private static ExtractionFailure limited(long retryAfter) {
        return new ExtractionFailure(ExtractionFailure.Kind.AI_RATE_LIMITED,
                "The extraction request limit was reached. Try again or enter the request manually.", retryAfter);
    }
}
