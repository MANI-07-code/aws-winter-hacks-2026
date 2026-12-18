package com.mani.sheltertrust.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginRateLimiterTests {
    private static final String ACCOUNT = "worker@example.test";

    @Test
    void accountAndSourceCountersAreIndependentAndExpire() {
        AtomicLong now = new AtomicLong();
        var limiter = new LoginRateLimiter(2, 2, 60, 10, now::get);
        failLogin(limiter, ACCOUNT, "source-a");
        failLogin(limiter, "WORKER@example.test", "source-b");
        assertBlocked(limiter, ACCOUNT, "source-c", 60);

        failLogin(limiter, "other@example.test", "source-a");
        assertBlocked(limiter, "third@example.test", "source-a", 60);
        assertThat(limiter.check("third@example.test", "source-c", () -> "authenticated")).isEqualTo("authenticated");

        now.set(TimeUnit.SECONDS.toNanos(59));
        assertBlocked(limiter, ACCOUNT, "source-a", 1);
        now.set(TimeUnit.SECONDS.toNanos(60));
        assertThat(limiter.check(ACCOUNT, "source-a", () -> true)).isTrue();
    }

    @Test
    void capacityIsBoundedAndSuccessfulAttemptsReleaseBothReservations() {
        AtomicLong now = new AtomicLong();
        var limiter = new LoginRateLimiter(1, 1, 60, 1, now::get);
        assertThat(limiter.check(ACCOUNT, "source-a", () -> true)).isTrue();
        assertThat(limiter.check("other@example.test", "source-b", () -> true)).isTrue();

        failLogin(limiter, ACCOUNT, "source-a");
        assertBlocked(limiter, "other@example.test", "source-b", 60);
        now.set(TimeUnit.SECONDS.toNanos(60));
        assertThat(limiter.check("other@example.test", "source-b", () -> true)).isTrue();
    }

    @Test
    void inFlightAttemptsReserveCapacityUntilTheyComplete() {
        var limiter = new LoginRateLimiter(1, 1, 60, 10, () -> 0L);
        assertThat(limiter.check(ACCOUNT, "source-a", () -> {
            assertBlocked(limiter, ACCOUNT, "source-b", 60);
            assertBlocked(limiter, "other@example.test", "source-a", 60);
            return true;
        })).isTrue();
        assertThat(limiter.check(ACCOUNT, "source-a", () -> true)).isTrue();
    }

    private static void failLogin(LoginRateLimiter limiter, String email, String source) {
        assertThatThrownBy(() -> limiter.check(email, source, () -> {
            throw new BadCredentialsException("Failed");
        })).isInstanceOf(BadCredentialsException.class);
    }

    private static void assertBlocked(LoginRateLimiter limiter, String email, String source, long retry) {
        assertThatThrownBy(() -> limiter.check(email, source, () -> {
            throw new AssertionError("A limited attempt must not reach password verification");
        })).isInstanceOfSatisfying(LoginRateLimiter.LimitExceeded.class,
                failure -> assertThat(failure.retryAfterSeconds()).isEqualTo(retry));
    }
}
