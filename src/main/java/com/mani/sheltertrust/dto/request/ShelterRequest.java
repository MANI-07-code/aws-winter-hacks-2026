package com.mani.sheltertrust.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ShelterRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank @Size(max = 255) String location,
        @NotNull Boolean hasWater,
        @NotNull Boolean hasToilets,
        @NotNull Boolean wheelchairAccessible
) {
}
