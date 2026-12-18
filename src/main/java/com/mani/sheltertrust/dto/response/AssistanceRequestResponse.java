package com.mani.sheltertrust.dto.response;

import com.mani.sheltertrust.entities.AssistanceRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.UUID;

public record AssistanceRequestResponse(
        @NotNull UUID id,
        @NotNull UUID workerId,
        @NotBlank String location,
        @Positive int totalPeople,
        @PositiveOrZero int elderlyCount,
        @PositiveOrZero int wheelchairUsers,
        @PositiveOrZero Integer availableVehicles,
        String additionalNotes,
        @NotNull Instant createdAt,
        Double latitude,
        Double longitude
) {
    public static AssistanceRequestResponse from(AssistanceRequest request) {
        return new AssistanceRequestResponse(request.getId(), request.getWorker().getId(), request.getLocation(),
                request.getTotalPeople(), request.getElderlyCount(), request.getWheelchairUsers(),
                request.getAvailableVehicles(), request.getAdditionalNotes(), request.getCreatedAt(),
                request.getLatitude(), request.getLongitude());
    }
}
