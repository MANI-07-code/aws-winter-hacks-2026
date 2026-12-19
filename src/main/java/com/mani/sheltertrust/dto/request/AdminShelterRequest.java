package com.mani.sheltertrust.dto.request;

import com.mani.sheltertrust.location.GeoPoint;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record AdminShelterRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank @Size(max = 255) String location,
        @NotNull Double latitude,
        @NotNull Double longitude,
        @NotNull @AssertTrue(message = "Review and verify the coordinates") Boolean coordinatesVerified,
        @NotNull Boolean hasWater,
        @NotNull Boolean hasToilets,
        @NotNull Boolean wheelchairAccessible,
        @NotNull UUID coordinatorId
) {
    @AssertTrue(message = "Latitude and longitude must be finite and within their geographic ranges")
    public boolean isCoordinatesValid() {
        return GeoPoint.validPair(latitude, longitude);
    }

    public ShelterRequest shelter() {
        return new ShelterRequest(name.strip(), location.strip(), hasWater, hasToilets, wheelchairAccessible,
                latitude, longitude);
    }
}
