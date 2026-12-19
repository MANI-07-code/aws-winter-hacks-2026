package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.ShelterInventory;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShelterInventoryRepository extends JpaRepository<ShelterInventory, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select inventory from ShelterInventory inventory where inventory.shelterId = :shelterId")
    Optional<ShelterInventory> findByShelterIdForUpdate(@Param("shelterId") UUID shelterId);

    @Query("""
            select shelter.id as shelterId, shelter.name as shelterName, shelter.location as location,
                shelter.latitude as latitude, shelter.longitude as longitude,
                shelter.hasWater as hasWater, shelter.hasToilets as hasToilets,
                shelter.wheelchairAccessible as wheelchairAccessible, inventory.beds as beds,
                inventory.blankets as blankets, inventory.reservedBeds as reservedBeds, inventory.pendingBeds as pendingBeds,
                inventory.outgoingHeld as outgoingHeld, inventory.protectedBeds as protectedBeds,
                inventory.protectedBlankets as protectedBlankets, inventory.protectedSurplus as protectedSurplus
            from ShelterInventory inventory join inventory.shelter shelter
            """)
    List<PlanningStock> findPlanningStock();

    interface PlanningStock {
        UUID getShelterId();
        String getShelterName();
        String getLocation();
        Double getLatitude();
        Double getLongitude();
        boolean getHasWater();
        boolean getHasToilets();
        boolean getWheelchairAccessible();
        int getBeds();
        int getBlankets();
        int getReservedBeds();
        int getPendingBeds();
        int getOutgoingHeld();
        int getProtectedBeds();
        int getProtectedBlankets();
        int getProtectedSurplus();
    }
}
