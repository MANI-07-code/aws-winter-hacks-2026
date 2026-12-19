package com.mani.sheltertrust.dto.response;

import com.mani.sheltertrust.entities.ShelterInventory;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.UUID;

public record ShelterInventoryResponse(
        @NotNull UUID shelterId,
        @PositiveOrZero int beds,
        @PositiveOrZero int blankets,
        @PositiveOrZero int reservedBeds,
        @PositiveOrZero int pendingBeds,
        @PositiveOrZero int outgoingHeld,
        @PositiveOrZero int protectedBeds,
        @PositiveOrZero int protectedBlankets,
        @PositiveOrZero int protectedSurplus,
        @PositiveOrZero int availableBeds,
        @PositiveOrZero int availableBlankets,
        @PositiveOrZero int usableCapacity,
        @PositiveOrZero int transferableBlankets,
        @NotNull Instant updatedAt
) {
    public static ShelterInventoryResponse from(ShelterInventory inventory) {
        return new ShelterInventoryResponse(inventory.getShelterId(), inventory.getBeds(),
                inventory.getBlankets(), inventory.getReservedBeds(), inventory.getPendingBeds(), inventory.getOutgoingHeld(),
                inventory.getProtectedBeds(), inventory.getProtectedBlankets(), inventory.getProtectedSurplus(),
                inventory.getAvailableBeds(), inventory.getAvailableBlankets(), inventory.getUsableCapacity(),
                inventory.getTransferableBlankets(), inventory.getUpdatedAt());
    }
}
