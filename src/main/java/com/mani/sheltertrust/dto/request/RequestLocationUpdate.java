package com.mani.sheltertrust.dto.request;

import com.mani.sheltertrust.location.GeoPoint;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RequestLocationUpdate(@NotBlank @Size(max = 500) String location,
                                    @NotNull Double latitude, @NotNull Double longitude) {
    @AssertTrue(message = "Latitude and longitude must be finite and within their geographic ranges")
    public boolean isCoordinatesValid() {
        return GeoPoint.validPair(latitude, longitude);
    }
}
