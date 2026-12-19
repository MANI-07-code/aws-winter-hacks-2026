package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.dto.response.AdminShelterResponse;
import com.mani.sheltertrust.entities.Shelter;
import com.mani.sheltertrust.enums.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShelterRepository extends JpaRepository<Shelter, UUID> {
    boolean existsByCoordinatorId(UUID coordinatorId);

    @Query("""
            select new com.mani.sheltertrust.dto.response.AdminShelterResponse(
                shelter.id, shelter.name, shelter.location, shelter.hasWater, shelter.hasToilets,
                shelter.wheelchairAccessible, coordinator.displayName,
                case when inventory.shelterId is null then false else true end)
            from Shelter shelter join shelter.coordinator coordinator
                left join ShelterInventory inventory on inventory.shelterId = shelter.id
            order by lower(shelter.name), shelter.id
            """)
    List<AdminShelterResponse> findAdminShelters();

    @Query("""
            select shelter from Shelter shelter join shelter.coordinator coordinator
            where coordinator.id = :coordinatorId and coordinator.role = :role
            """)
    Optional<Shelter> findByCoordinatorAndRole(@Param("coordinatorId") UUID coordinatorId, @Param("role") Role role);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select shelter from Shelter shelter where shelter.id = :shelterId")
    Optional<Shelter> findByIdForUpdate(@Param("shelterId") UUID shelterId);

    @Query(value = """
            select coordinator.role from shelter
            join app_user coordinator on coordinator.id = shelter.coordinator_id
            where shelter.id = :shelterId and coordinator.id = :coordinatorId
            for share of coordinator
            """, nativeQuery = true)
    Optional<String> lockCurrentCoordinatorRole(@Param("shelterId") UUID shelterId,
                                                @Param("coordinatorId") UUID coordinatorId);

    @Query("""
            select coordinator.role from Shelter shelter join shelter.coordinator coordinator
            where shelter.id = :shelterId and coordinator.id = :coordinatorId
            """)
    Optional<Role> findCurrentCoordinatorRole(@Param("shelterId") UUID shelterId,
                                              @Param("coordinatorId") UUID coordinatorId);
}
