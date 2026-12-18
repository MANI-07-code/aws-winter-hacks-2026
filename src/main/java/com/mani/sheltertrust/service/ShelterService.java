package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.request.ShelterRequest;
import com.mani.sheltertrust.dto.response.ShelterResponse;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.entities.Shelter;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.exception.UnauthorizedOperationException;
import com.mani.sheltertrust.repositories.ShelterRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.UUID;

@Service
@Validated
@Transactional(readOnly = true)
public class ShelterService {
    private static final String DUPLICATE_COORDINATOR = "Coordinator already manages a shelter";

    private final ShelterRepository shelters;
    private final AppUsersService users;

    public ShelterService(ShelterRepository shelters, AppUsersService users) {
        this.shelters = shelters;
        this.users = users;
    }

    @Transactional
    public @Valid ShelterResponse registerShelter(@NotNull UUID coordinatorId, @NotNull @Valid ShelterRequest request) {
        AppUsers coordinator = users.findUser(coordinatorId);
        requireCoordinator(coordinator);
        if (shelters.existsByCoordinatorId(coordinatorId)) {
            throw new DuplicateResourceException(DUPLICATE_COORDINATOR);
        }

        Shelter shelter = new Shelter();
        shelter.setCoordinator(coordinator);
        applyInformation(shelter, request);
        try {
            return ShelterResponse.from(shelters.saveAndFlush(shelter));
        } catch (DataIntegrityViolationException failure) {
            throw DuplicateResourceException.translate(failure, DUPLICATE_COORDINATOR, "uq_shelter_coordinator");
        }
    }

    public @Valid ShelterResponse getShelterById(@NotNull UUID shelterId) {
        return ShelterResponse.from(findShelter(shelterId));
    }

    public List<@Valid ShelterResponse> listShelters() {
        return shelters.findAll().stream().map(ShelterResponse::from).toList();
    }

    @Transactional
    public @Valid ShelterResponse updateShelter(@NotNull UUID shelterId, @NotNull UUID coordinatorId,
                                                @NotNull @Valid ShelterRequest request) {
        Shelter shelter = findOwnedShelter(shelterId, coordinatorId);
        applyInformation(shelter, request);
        shelters.flush();
        return ShelterResponse.from(shelter);
    }

    Shelter findOwnedShelter(UUID shelterId, UUID coordinatorId) {
        Shelter shelter = findShelter(shelterId);
        AppUsers coordinator = shelter.getCoordinator();
        if (!coordinatorId.equals(coordinator.getId())) {
            throw new UnauthorizedOperationException("Only the assigned coordinator can manage this shelter");
        }
        requireCoordinator(coordinator);
        return shelter;
    }

    private Shelter findShelter(UUID shelterId) {
        return shelters.findById(shelterId)
                .orElseThrow(() -> new ResourceNotFoundException("Shelter not found: " + shelterId));
    }

    private static void requireCoordinator(AppUsers user) {
        if (user.getRole() != Role.COORDINATOR) {
            throw new UnauthorizedOperationException("Only coordinators can manage shelters");
        }
    }

    private static void applyInformation(Shelter shelter, ShelterRequest request) {
        shelter.setName(request.name());
        shelter.setLocation(request.location());
        shelter.setHasWater(request.hasWater());
        shelter.setHasToilets(request.hasToilets());
        shelter.setWheelchairAccessible(request.wheelchairAccessible());
    }
}
