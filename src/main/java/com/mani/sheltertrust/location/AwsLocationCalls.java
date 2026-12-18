package com.mani.sheltertrust.location;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkException;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static com.mani.sheltertrust.location.LocationFailure.Kind.*;

@Component
@ConditionalOnProperty(name = "sheltertrust.location.provider", havingValue = "aws")
class AwsLocationCalls {
    private final Semaphore inFlight;
    private final int unitsPerMinute;
    private long windowStart = System.nanoTime();
    private int used;

    AwsLocationCalls(@Value("${sheltertrust.location.max-concurrent-calls}") int concurrency,
                     @Value("${sheltertrust.location.max-units-per-minute}") int unitsPerMinute) {
        if (concurrency < 1 || unitsPerMinute < 1) {
            throw new IllegalArgumentException("Location concurrency and rate limits must be positive");
        }
        this.inFlight = new Semaphore(concurrency);
        this.unitsPerMinute = unitsPerMinute;
    }

    <T> T call(int units, Supplier<T> operation) {
        if (!inFlight.tryAcquire()) {
            throw busy();
        }
        try {
            reserve(units);
            return operation.get();
        } catch (ApiCallTimeoutException | ApiCallAttemptTimeoutException timeout) {
            throw new LocationFailure(LOCATION_TIMEOUT, "The location provider timed out. Try again.");
        } catch (AwsServiceException failure) {
            if (failure.isThrottlingException() || failure.statusCode() == 429) {
                throw busy();
            }
            throw unavailable();
        } catch (SdkException failure) {
            throw unavailable();
        } finally {
            inFlight.release();
        }
    }

    private synchronized void reserve(int units) {
        long now = System.nanoTime();
        if (now - windowStart >= TimeUnit.MINUTES.toNanos(1)) {
            used = 0;
            windowStart = now;
        }
        if (units > unitsPerMinute - used) {
            throw busy();
        }
        used += units;
    }

    static LocationFailure unavailable() {
        return new LocationFailure(LOCATION_UNAVAILABLE, "The location provider is temporarily unavailable. Try again.");
    }

    private static LocationFailure busy() {
        return new LocationFailure(LOCATION_THROTTLED, "The location request limit was reached. Try again shortly.");
    }
}
