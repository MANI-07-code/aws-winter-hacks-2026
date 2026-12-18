package com.mani.sheltertrust.dto.response;

import com.mani.sheltertrust.entities.Shelter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public record ShelterResponse(
        @NotNull UUID id,
        @NotBlank String name,
        @NotBlank String location,
        boolean hasWater,
        boolean hasToilets,
        boolean wheelchairAccessible,
        @NotNull UUID coordinatorId,
        @NotNull Instant updatedAt,
        Double latitude,
        Double longitude
) {
    public static ShelterResponse from(Shelter shelter) {
        return new ShelterResponse(shelter.getId(), shelter.getName(), shelter.getLocation(),
                shelter.getHasWater(), shelter.getHasToilets(), shelter.getWheelchairAccessible(),
                shelter.getCoordinator().getId(), shelter.getUpdatedAt(), shelter.getLatitude(), shelter.getLongitude());
    }
}
