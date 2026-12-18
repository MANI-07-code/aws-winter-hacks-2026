package com.mani.sheltertrust.location;

import java.util.List;

public record GeoPoint(double latitude, double longitude) {
    public GeoPoint {
        if (!valid(latitude, longitude)) {
            throw new IllegalArgumentException("Invalid geographic coordinates");
        }
        // The two representations of zero describe the same position.
        latitude = latitude == 0 ? 0 : latitude;
        longitude = longitude == 0 ? 0 : longitude;
    }

    public static boolean validPair(Double latitude, Double longitude) {
        return latitude == null && longitude == null
                || latitude != null && longitude != null && valid(latitude, longitude);
    }

    public static GeoPoint ofNullable(Double latitude, Double longitude) {
        return latitude == null && longitude == null ? null : new GeoPoint(latitude, longitude);
    }

    public List<Double> awsPosition() {
        return List.of(longitude, latitude);
    }

    public static GeoPoint fromAws(List<Double> position) {
        if (position == null || position.size() != 2 || position.get(0) == null || position.get(1) == null) {
            throw new IllegalArgumentException("Invalid geographic position");
        }
        return new GeoPoint(position.get(1), position.get(0));
    }

    private static boolean valid(double latitude, double longitude) {
        return Double.isFinite(latitude) && latitude >= -90 && latitude <= 90
                && Double.isFinite(longitude) && longitude >= -180 && longitude <= 180;
    }
}
