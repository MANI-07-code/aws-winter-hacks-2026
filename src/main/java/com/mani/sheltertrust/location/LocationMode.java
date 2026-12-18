package com.mani.sheltertrust.location;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class LocationMode {
    private final boolean aws;

    public LocationMode(@Value("${sheltertrust.location.provider:simulated}") String provider) {
        if (!provider.equalsIgnoreCase("aws") && !provider.equalsIgnoreCase("simulated")) {
            throw new IllegalArgumentException("LOCATION_PROVIDER must be simulated or aws");
        }
        this.aws = provider.equalsIgnoreCase("aws");
    }

    public boolean aws() {
        return aws;
    }

    public void requireCoordinates(Double latitude, Double longitude) {
        if (aws && (latitude == null || longitude == null)) {
            throw new LocationFailure(LocationFailure.Kind.COORDINATES_REQUIRED,
                    "Verify and supply both latitude and longitude");
        }
    }
}
