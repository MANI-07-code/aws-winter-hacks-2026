package com.mani.sheltertrust.allocation;

import com.mani.sheltertrust.location.DistanceSource;
import com.mani.sheltertrust.location.RoutingLocation;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public interface DistanceProvider {
    BigDecimal distanceKm(String origin, String destination);

    default DistanceSource source() {
        return DistanceSource.SIMULATED;
    }

    default Map<Leg, BigDecimal> distances(Set<Leg> legs) {
        Map<Leg, BigDecimal> result = new LinkedHashMap<>();
        legs.forEach(leg -> result.put(leg, distanceKm(leg.origin().label(), leg.destination().label())));
        return result;
    }

    record Leg(RoutingLocation origin, RoutingLocation destination) {
    }
}
