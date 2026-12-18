package com.mani.sheltertrust.dto.request;

import com.mani.sheltertrust.location.GeoPoint;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public record CreateAssistanceRequest(
        @NotBlank @Size(max = 500) String location,
        @NotNull @Positive Integer totalPeople,
        @NotNull @PositiveOrZero Integer elderlyCount,
        @NotNull @PositiveOrZero Integer wheelchairUsers,
        @PositiveOrZero Integer availableVehicles,
        String additionalNotes,
        Double latitude,
        Double longitude
) {
    public CreateAssistanceRequest(String location, Integer totalPeople, Integer elderlyCount, Integer wheelchairUsers,
                                   Integer availableVehicles, String additionalNotes) {
        this(location, totalPeople, elderlyCount, wheelchairUsers, availableVehicles, additionalNotes, null, null);
    }

    @AssertTrue(message = "Provide finite latitude and longitude together within their geographic ranges")
    public boolean isCoordinatesValid() {
        return GeoPoint.validPair(latitude, longitude);
    }
}
