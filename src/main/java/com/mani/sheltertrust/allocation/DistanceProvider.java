package com.mani.sheltertrust.allocation;

import java.math.BigDecimal;

public interface DistanceProvider {
    BigDecimal distanceKm(String origin, String destination);
}
