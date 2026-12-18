package com.mani.sheltertrust.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class LoginRateLimiter {
    private final int accountLimit;
    private final int sourceLimit;
    private final int maxKeys;
    private final long windowNanos;
    private final LongSupplier clock;

    private final Map<String, Integer> accounts = new HashMap<>();
    private final Map<String, Integer> sources = new HashMap<>();
    private long windowStart;

    @Autowired
    public LoginRateLimiter(@Value("${sheltertrust.security.login-account-limit}") int accountLimit,
                            @Value("${sheltertrust.security.login-source-limit}") int sourceLimit,
                            @Value("${sheltertrust.security.login-window-seconds}") int windowSeconds) {
        this(accountLimit, sourceLimit, windowSeconds, 10_000, System::nanoTime);
    }

    LoginRateLimiter(int accountLimit, int sourceLimit, int windowSeconds, int maxKeys, LongSupplier clock) {
        if (accountLimit < 1 || sourceLimit < 1 || windowSeconds < 1 || maxKeys < 1) {
            throw new IllegalArgumentException("Login rate limiter settings must be positive");
        }
        this.accountLimit = accountLimit;
        this.sourceLimit = sourceLimit;
        this.maxKeys = maxKeys;
        this.windowNanos = TimeUnit.SECONDS.toNanos(windowSeconds);
        this.clock = clock;
        this.windowStart = clock.getAsLong();
    }

    public <T> T check(String email, String source, Supplier<T> authenticate) {
        String account = email.toLowerCase(Locale.ROOT);
        long reservation = reserve(account, source);
        boolean failedCredentials = false;
        try {
            return authenticate.get();
        } catch (BadCredentialsException failure) {
            failedCredentials = true;
            throw failure;
        } finally {
            if (!failedCredentials) {
                refund(account, source, reservation);
            }
        }
    }

    private synchronized long reserve(String account, String source) {
        long now = clock.getAsLong();
        if (now - windowStart >= windowNanos) {
            accounts.clear();
            sources.clear();
            windowStart = now;
        }

        int accountAttempts = accounts.getOrDefault(account, 0);
        int sourceAttempts = sources.getOrDefault(source, 0);
        if (accountAttempts >= accountLimit || sourceAttempts >= sourceLimit
                || (accountAttempts == 0 && accounts.size() >= maxKeys)
                || (sourceAttempts == 0 && sources.size() >= maxKeys)) {
            long remaining = windowNanos - (now - windowStart);
            throw new LimitExceeded(TimeUnit.NANOSECONDS.toSeconds(remaining - 1) + 1);
        }

        // Count in-flight attempts so parallel guesses cannot exceed either limit.
        accounts.put(account, accountAttempts + 1);
        sources.put(source, sourceAttempts + 1);
        return windowStart;
    }

    private synchronized void refund(String account, String source, long reservation) {
        if (windowStart == reservation) {
            accounts.computeIfPresent(account, (key, count) -> count == 1 ? null : count - 1);
            sources.computeIfPresent(source, (key, count) -> count == 1 ? null : count - 1);
        }
    }

    public static final class LimitExceeded extends RuntimeException {
        private final long retryAfterSeconds;

        private LimitExceeded(long retryAfterSeconds) {
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public long retryAfterSeconds() {
            return retryAfterSeconds;
        }
    }
}
