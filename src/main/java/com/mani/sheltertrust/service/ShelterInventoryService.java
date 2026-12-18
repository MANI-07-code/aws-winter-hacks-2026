package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.request.ShelterInventoryRequest;
import com.mani.sheltertrust.dto.response.ShelterInventoryResponse;
import com.mani.sheltertrust.entities.Shelter;
import com.mani.sheltertrust.entities.ShelterInventory;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.repositories.ShelterInventoryRepository;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.UUID;

@Service
@Validated
@Transactional(readOnly = true)
public class ShelterInventoryService {
    private static final String DUPLICATE_INVENTORY = "Shelter inventory already exists";

    private final ShelterInventoryRepository inventories;
    private final ShelterService shelters;
    private final EntityManager entityManager;

    public ShelterInventoryService(ShelterInventoryRepository inventories, ShelterService shelters,
                                   EntityManager entityManager) {
        this.inventories = inventories;
        this.shelters = shelters;
        this.entityManager = entityManager;
    }

    @Transactional
    public @Valid ShelterInventoryResponse createInventory(@NotNull UUID shelterId, @NotNull UUID coordinatorId,
                                                          @NotNull @Valid ShelterInventoryRequest request) {
        Shelter shelter = shelters.findOwnedShelter(shelterId, coordinatorId);
        if (inventories.existsById(shelterId)) {
            throw new DuplicateResourceException(DUPLICATE_INVENTORY);
        }

        ShelterInventory inventory = new ShelterInventory();
        inventory.setShelter(shelter);
        inventory.setBeds(request.beds());
        inventory.setBlankets(request.blankets());
        try {
            return ShelterInventoryResponse.from(inventories.saveAndFlush(inventory));
        } catch (DataIntegrityViolationException failure) {
            throw DuplicateResourceException.translate(failure, DUPLICATE_INVENTORY, "shelter_inventory_pkey");
        }
    }

    public @Valid ShelterInventoryResponse getInventory(@NotNull UUID shelterId) {
        return inventories.findById(shelterId)
                .map(ShelterInventoryResponse::from)
                .orElseThrow(() -> inventoryNotFound(shelterId));
    }

    @Transactional
    public @Valid ShelterInventoryResponse updateInventory(@NotNull UUID shelterId, @NotNull UUID coordinatorId,
                                                          @NotNull @Valid ShelterInventoryRequest request) {
        shelters.findOwnedShelter(shelterId, coordinatorId);
        ShelterInventory inventory = inventories.findByShelterIdForUpdate(shelterId)
                .orElseThrow(() -> inventoryNotFound(shelterId));
        // The lock protects the row, but a previously loaded entity can still hold stale values.
        entityManager.refresh(inventory);

        if (request.beds() < inventory.getReservedBeds()) {
            throw new InvalidBusinessOperationException("Beds cannot be reduced below existing reservations");
        }
        long committedBlankets = (long) inventory.getReservedBeds() + inventory.getOutgoingHeld();
        if (request.blankets() < committedBlankets) {
            throw new InvalidBusinessOperationException("Blankets cannot be reduced below reserved and held stock");
        }

        inventory.setBeds(request.beds());
        inventory.setBlankets(request.blankets());
        inventories.flush();
        return ShelterInventoryResponse.from(inventory);
    }

    private static ResourceNotFoundException inventoryNotFound(UUID shelterId) {
        return new ResourceNotFoundException("Inventory not found for shelter: " + shelterId);
    }
}
