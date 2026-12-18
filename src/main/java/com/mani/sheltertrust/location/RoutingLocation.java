package com.mani.sheltertrust.location;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public record RoutingLocation(String label, GeoPoint point) {
    public RoutingLocation(String label, Double latitude, Double longitude) {
        this(label, GeoPoint.ofNullable(latitude, longitude));
    }

    public String snapshot() {
        String value = point == null ? "missing\n" + label : point.latitude() + "\n" + point.longitude() + "\n" + label;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is required", missing);
        }
    }
}
