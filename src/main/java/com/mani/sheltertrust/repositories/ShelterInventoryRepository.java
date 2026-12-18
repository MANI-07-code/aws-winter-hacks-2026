package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.ShelterInventory;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ShelterInventoryRepository extends JpaRepository<ShelterInventory, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select inventory from ShelterInventory inventory where inventory.shelterId = :shelterId")
    Optional<ShelterInventory> findByShelterIdForUpdate(@Param("shelterId") UUID shelterId);
}
