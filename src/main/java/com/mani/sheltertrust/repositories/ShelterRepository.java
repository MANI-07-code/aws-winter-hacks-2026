package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.Shelter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ShelterRepository extends JpaRepository<Shelter, UUID> {
    boolean existsByCoordinatorId(UUID coordinatorId);
}
