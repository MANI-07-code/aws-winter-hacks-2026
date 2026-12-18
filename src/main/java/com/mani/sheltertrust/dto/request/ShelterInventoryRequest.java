package com.mani.sheltertrust.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record ShelterInventoryRequest(
        @NotNull @PositiveOrZero Integer beds,
        @NotNull @PositiveOrZero Integer blankets
) {
}
