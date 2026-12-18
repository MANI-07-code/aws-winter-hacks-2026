package com.mani.sheltertrust.allocation;

import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.math.BigDecimal;
import java.util.Objects;

/** Stable sample distances in kilometers. Location strings are labels, not coordinates. */
@Component
@ConditionalOnProperty(name = "sheltertrust.location.provider", havingValue = "simulated", matchIfMissing = true)
public class SimulatedDistanceProvider implements DistanceProvider {
    @Override
    public BigDecimal distanceKm(String origin, String destination) {
        int order = origin.compareTo(destination);
        if (order == 0) {
            return BigDecimal.ZERO;
        }
        int hash = order < 0 ? Objects.hash(origin, destination) : Objects.hash(destination, origin);
        return BigDecimal.valueOf(100 + Math.floorMod(hash, 1901), 2);
    }
}
