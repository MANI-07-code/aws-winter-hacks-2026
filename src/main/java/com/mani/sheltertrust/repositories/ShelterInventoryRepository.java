package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.ShelterInventory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ShelterInventoryRepository extends JpaRepository<ShelterInventory, UUID> {
}
