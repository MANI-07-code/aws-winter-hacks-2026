package com.mani.sheltertrust.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public record CreateAssistanceRequest(
        @NotBlank String location,
        @NotNull @Positive Integer totalPeople,
        @NotNull @PositiveOrZero Integer elderlyCount,
        @NotNull @PositiveOrZero Integer wheelchairUsers,
        @PositiveOrZero Integer availableVehicles,
        String additionalNotes
) {
}
