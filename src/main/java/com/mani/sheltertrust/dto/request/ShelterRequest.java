package com.mani.sheltertrust.dto.request;

import com.mani.sheltertrust.location.GeoPoint;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ShelterRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank @Size(max = 255) String location,
        @NotNull Boolean hasWater,
        @NotNull Boolean hasToilets,
        @NotNull Boolean wheelchairAccessible,
        Double latitude,
        Double longitude
) {
    public ShelterRequest(String name, String location, Boolean hasWater, Boolean hasToilets, Boolean wheelchairAccessible) {
        this(name, location, hasWater, hasToilets, wheelchairAccessible, null, null);
    }

    @AssertTrue(message = "Provide finite latitude and longitude together within their geographic ranges")
    public boolean isCoordinatesValid() {
        return GeoPoint.validPair(latitude, longitude);
    }
}
