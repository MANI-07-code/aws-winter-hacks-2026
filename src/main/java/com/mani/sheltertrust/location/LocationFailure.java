package com.mani.sheltertrust.location;

public final class LocationFailure extends RuntimeException {
    public enum Kind {
        COORDINATES_REQUIRED, LOCATION_DISABLED, ROUTE_UNREACHABLE, LOCATION_STALE,
        LOCATION_LIMIT_EXCEEDED, LOCATION_THROTTLED, LOCATION_TIMEOUT, LOCATION_UNAVAILABLE
    }

    private final Kind kind;

    public LocationFailure(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
