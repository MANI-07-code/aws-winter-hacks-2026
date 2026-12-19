package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.request.ShelterInventoryRequest;
import com.mani.sheltertrust.dto.response.ShelterInventoryResponse;
import com.mani.sheltertrust.dto.response.ShelterAvailabilityResponse;
import com.mani.sheltertrust.repositories.ShelterInventoryRepository.PlanningStock;
import com.mani.sheltertrust.entities.Shelter;
import com.mani.sheltertrust.entities.ShelterInventory;
import com.mani.sheltertrust.enums.TransferStatus;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.repositories.ResourceTransferRepository;
import com.mani.sheltertrust.repositories.ShelterInventoryRepository;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@Validated
@Transactional(readOnly = true)
public class ShelterInventoryService {
    private static final String DUPLICATE_INVENTORY = "Shelter inventory already exists";

    private final ShelterInventoryRepository inventories;
    private final ShelterService shelters;
    private final EntityManager entityManager;
    private final ResourceTransferRepository transfers;

    public ShelterInventoryService(ShelterInventoryRepository inventories, ShelterService shelters,
                                   EntityManager entityManager, ResourceTransferRepository transfers) {
        this.inventories = inventories;
        this.shelters = shelters;
        this.entityManager = entityManager;
        this.transfers = transfers;
    }

    @Transactional
    public @Valid ShelterInventoryResponse createInventory(@NotNull UUID shelterId, @NotNull UUID coordinatorId,
                                                          @NotNull @Valid ShelterInventoryRequest request) {
        Shelter shelter = shelters.findOwnedShelterForUpdate(shelterId, coordinatorId);
        if (inventories.existsById(shelterId)) {
            throw new DuplicateResourceException(DUPLICATE_INVENTORY);
        }

        ShelterInventory inventory = new ShelterInventory();
        inventory.setShelter(shelter);
        inventory.setBeds(request.beds());
        inventory.setBlankets(request.blankets());
        try {
            ShelterInventory saved = inventories.saveAndFlush(inventory);
            WorkflowLockOrder.inserted(WorkflowLockOrder.Row.INVENTORY, saved.getShelterId());
            return ShelterInventoryResponse.from(saved);
        } catch (DataIntegrityViolationException failure) {
            throw DuplicateResourceException.translate(failure, DUPLICATE_INVENTORY, "shelter_inventory_pkey");
        }
    }

    public @Valid ShelterInventoryResponse getInventory(@NotNull UUID shelterId) {
        return inventories.findById(shelterId)
                .map(ShelterInventoryResponse::from)
                .orElseThrow(() -> inventoryNotFound(shelterId));
    }

    public ShelterInventoryResponse getForCoordinator(UUID shelterId, UUID coordinatorId) {
        shelters.requireCurrentCoordinator(shelterId, coordinatorId);
        return getInventory(shelterId);
    }

    public List<ShelterAvailabilityResponse> listEligibleAvailability() {
        return inventories.findPlanningStock().stream().filter(stock -> stock.getHasWater() && stock.getHasToilets())
                .map(stock -> {
                    ShelterInventory counts = stockCounts(stock);
                    return new ShelterAvailabilityResponse(stock.getShelterId(), stock.getShelterName(),
                            stock.getLocation(), stock.getWheelchairAccessible(), counts.getAvailableBeds(),
                            counts.getAvailableBlankets(), counts.getUsableCapacity(), stock.getLatitude(), stock.getLongitude());
                }).sorted(Comparator.comparing(ShelterAvailabilityResponse::name)
                        .thenComparing(ShelterAvailabilityResponse::shelterId)).toList();
    }

    static ShelterInventory stockCounts(PlanningStock stock) {
        return new ShelterInventory(stock.getShelterId(), null, stock.getBeds(), stock.getBlankets(),
                stock.getReservedBeds(), stock.getPendingBeds(), stock.getOutgoingHeld(),
                stock.getProtectedBeds(), stock.getProtectedBlankets(), stock.getProtectedSurplus(), null);
    }

    @Transactional
    public @Valid ShelterInventoryResponse updateInventory(@NotNull UUID shelterId, @NotNull UUID coordinatorId,
                                                          @NotNull @Valid ShelterInventoryRequest request) {
        shelters.findOwnedShelterForUpdate(shelterId, coordinatorId);
        ShelterInventory inventory = lockInventory(shelterId);

        if (request.beds() < (long) inventory.getReservedBeds() + inventory.getPendingBeds() + inventory.getProtectedBeds()) {
            throw new InvalidBusinessOperationException("Beds cannot be reduced below existing reservations and pending commitments");
        }
        long surplus = (long) inventory.getOutgoingHeld() + inventory.getProtectedSurplus();
        long committedBlankets = inventory.getReservedBeds() + surplus + inventory.getProtectedBlankets();
        if (request.blankets() < committedBlankets) {
            throw new InvalidBusinessOperationException("Blankets cannot be reduced below reserved and held stock");
        }

        if (surplus > 0 && request.blankets() < request.beds() + surplus) {
            throw new InvalidBusinessOperationException("Blankets held for outgoing transfers must remain surplus");
        }

        requireRoomForIncoming(shelterId, request.blankets(), 0);
        inventory.setBeds(request.beds());
        inventory.setBlankets(request.blankets());
        inventories.flush();
        return ShelterInventoryResponse.from(inventory);
    }

    void requireRoomForIncoming(UUID shelterId, int blankets, long newIncoming) {
        long alreadyIncoming = transfers.sumExpectedIncoming(shelterId, Set.of(TransferStatus.INITIATED, TransferStatus.IN_TRANSIT));
        if (newIncoming > (long) Integer.MAX_VALUE - blankets - alreadyIncoming) {
            throw new InvalidBusinessOperationException("No stock capacity to record expected blanket deliveries");
        }
    }

    ShelterInventory lockInventory(UUID shelterId) {
        WorkflowLockOrder.beforeLock(WorkflowLockOrder.Row.INVENTORY, shelterId);
        ShelterInventory inventory = inventories.findByShelterIdForUpdate(shelterId)
                .orElseThrow(() -> inventoryNotFound(shelterId));
        entityManager.refresh(inventory);
        return inventory;
    }

    private static ResourceNotFoundException inventoryNotFound(UUID shelterId) {
        return new ResourceNotFoundException("Inventory not found for shelter: " + shelterId);
    }
}
