package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.request.ShelterRequest;
import com.mani.sheltertrust.dto.response.AdminShelterResponse;
import com.mani.sheltertrust.dto.response.CoordinatorOption;
import com.mani.sheltertrust.dto.response.ShelterResponse;
import com.mani.sheltertrust.entities.Shelter;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.enums.TransferStatus;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.exception.UnauthorizedOperationException;
import com.mani.sheltertrust.repositories.AllocationRepository;
import com.mani.sheltertrust.repositories.AppUsersRepository;
import com.mani.sheltertrust.repositories.ResourceTransferRepository;
import com.mani.sheltertrust.repositories.ShelterRepository;
import com.mani.sheltertrust.location.LocationMode;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@Validated
@Transactional(readOnly = true)
public class ShelterService {
    private static final String DUPLICATE_COORDINATOR = "Coordinator already manages a shelter";

    private final ShelterRepository shelters;
    private static final Set<PlanStatus> COMMITTED_PLANS = Set.of(PlanStatus.APPROVED, PlanStatus.CONFIRMED);
    private static final Set<TransferStatus> EXECUTING_TRANSFERS = Set.of(TransferStatus.INITIATED, TransferStatus.IN_TRANSIT);

    private final AppUsersRepository users;
    private final AllocationRepository allocations;
    private final ResourceTransferRepository transfers;
    private final EntityManager entityManager;
    private final LocationMode locationMode;

    public ShelterService(ShelterRepository shelters, AppUsersRepository users, AllocationRepository allocations,
                          ResourceTransferRepository transfers, EntityManager entityManager, LocationMode locationMode) {
        this.shelters = shelters;
        this.users = users;
        this.allocations = allocations;
        this.transfers = transfers;
        this.entityManager = entityManager;
        this.locationMode = locationMode;
    }

    @Transactional
    public @Valid ShelterResponse registerShelter(@NotNull UUID coordinatorId, @NotNull @Valid ShelterRequest request) {
        String role = users.lockRoleForShelterRegistration(coordinatorId)
                .orElseThrow(() -> new ResourceNotFoundException("Coordinator not found"));
        if (!Role.COORDINATOR.name().equals(role)) {
            throw new UnauthorizedOperationException("Only coordinators can manage shelters");
        }
        if (shelters.existsByCoordinatorId(coordinatorId)) {
            throw new DuplicateResourceException(DUPLICATE_COORDINATOR);
        }

        locationMode.requireCoordinates(request.latitude(), request.longitude());
        Shelter shelter = new Shelter();
        shelter.setCoordinator(users.getReferenceById(coordinatorId));
        shelter.setLatitude(request.latitude());
        shelter.setLongitude(request.longitude());
        applyInformation(shelter, request);
        try {
            Shelter saved = shelters.saveAndFlush(shelter);
            WorkflowLockOrder.inserted(WorkflowLockOrder.Row.SHELTER, saved.getId());
            return ShelterResponse.from(saved);
        } catch (DataIntegrityViolationException failure) {
            throw DuplicateResourceException.translate(failure, DUPLICATE_COORDINATOR, "uq_shelter_coordinator");
        }
    }

    public List<AdminShelterResponse> listForAdmin() {
        return shelters.findAdminShelters();
    }

    public List<CoordinatorOption> listAvailableCoordinators() {
        return users.findUnassignedCoordinators(Role.COORDINATOR);
    }

    public @Valid ShelterResponse getShelterById(@NotNull UUID shelterId) {
        return ShelterResponse.from(findShelter(shelterId));
    }

    public ShelterResponse getForCoordinator(UUID shelterId, UUID coordinatorId) {
        Shelter shelter = findShelter(shelterId);
        requireCurrentCoordinator(shelterId, coordinatorId);
        return ShelterResponse.from(shelter);
    }

    public ShelterResponse getMine(UUID coordinatorId) {
        return findCurrentShelter(coordinatorId).map(ShelterResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("No shelter assigned"));
    }

    Optional<Shelter> findCurrentShelter(UUID coordinatorId) {
        return shelters.findByCoordinatorAndRole(coordinatorId, Role.COORDINATOR);
    }

    public List<@Valid ShelterResponse> listShelters() {
        return shelters.findAll().stream().map(ShelterResponse::from).toList();
    }

    @Transactional
    public @Valid ShelterResponse updateShelter(@NotNull UUID shelterId, @NotNull UUID coordinatorId,
                                                @NotNull @Valid ShelterRequest request) {
        Shelter shelter = findOwnedShelterForUpdate(shelterId, coordinatorId);
        // Donor-only shelters may already lack facilities. Protect existing ones during transfers.
        boolean removesFacility = (shelter.getHasWater() && !request.hasWater())
                || (shelter.getHasToilets() && !request.hasToilets());
        if (((!request.hasWater() || !request.hasToilets())
                && allocations.hasCommittedAllocations(shelterId, COMMITTED_PLANS, 0))
                || (removesFacility && transfers.hasExecutingTransfers(shelterId, EXECUTING_TRANSFERS))) {
            throw new InvalidBusinessOperationException("Facilities are required for existing commitments");
        }
        if (!request.wheelchairAccessible() && allocations.hasCommittedAllocations(shelterId, COMMITTED_PLANS, 1)) {
            throw new InvalidBusinessOperationException("Wheelchair accessibility is required for existing commitments");
        }
        boolean sameAddress = Objects.equals(shelter.getLocation(), request.location());
        Double latitude = sameAddress && request.latitude() == null ? shelter.getLatitude() : request.latitude();
        Double longitude = sameAddress && request.longitude() == null ? shelter.getLongitude() : request.longitude();
        locationMode.requireCoordinates(latitude, longitude);
        if ((!sameAddress || !Objects.equals(latitude, shelter.getLatitude()) || !Objects.equals(longitude, shelter.getLongitude()))
                && (allocations.hasCommittedAllocations(shelterId, Set.of(PlanStatus.APPROVED), 0)
                || transfers.hasExecutingTransfers(shelterId, EXECUTING_TRANSFERS))) {
            throw new InvalidBusinessOperationException("The shelter location is required for an active approved workflow");
        }
        applyInformation(shelter, request);
        shelter.setLatitude(latitude);
        shelter.setLongitude(longitude);
        shelters.flush();
        return ShelterResponse.from(shelter);
    }

    Shelter findOwnedShelterForUpdate(UUID shelterId, UUID coordinatorId) {
        Shelter shelter = lockShelter(shelterId);
        requireCurrentCoordinator(shelterId, coordinatorId);
        return shelter;
    }

    Shelter lockShelter(UUID shelterId) {
        WorkflowLockOrder.beforeLock(WorkflowLockOrder.Row.SHELTER, shelterId);
        Shelter shelter = shelters.findByIdForUpdate(shelterId)
                .orElseThrow(() -> new ResourceNotFoundException("Shelter not found: " + shelterId));
        entityManager.refresh(shelter);
        return shelter;
    }

    void requireCurrentCoordinator(UUID shelterId, UUID actorId) {
        if (!isCurrentCoordinator(shelterId, actorId)) {
            throw new UnauthorizedOperationException("Only the assigned coordinator can manage this shelter");
        }
    }

    // The workflow already holds the shelter lock. Keep the actor's role stable through commit.
    void lockAndRequireCurrentCoordinator(UUID shelterId, UUID actorId) {
        if (shelters.lockCurrentCoordinatorRole(shelterId, actorId).filter(Role.COORDINATOR.name()::equals).isEmpty()) {
            throw new UnauthorizedOperationException("Only the assigned coordinator can manage this shelter");
        }
    }

    boolean isCurrentCoordinator(UUID shelterId, UUID actorId) {
        return shelters.findCurrentCoordinatorRole(shelterId, actorId).orElse(null) == Role.COORDINATOR;
    }

    private Shelter findShelter(UUID shelterId) {
        return shelters.findById(shelterId)
                .orElseThrow(() -> new ResourceNotFoundException("Shelter not found: " + shelterId));
    }

    private static void applyInformation(Shelter shelter, ShelterRequest request) {
        shelter.setName(request.name());
        shelter.setLocation(request.location());
        shelter.setHasWater(request.hasWater());
        shelter.setHasToilets(request.hasToilets());
        shelter.setWheelchairAccessible(request.wheelchairAccessible());
    }
}
