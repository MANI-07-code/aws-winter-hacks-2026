package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.Shelter;
import com.mani.sheltertrust.enums.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ShelterRepository extends JpaRepository<Shelter, UUID> {
    boolean existsByCoordinatorId(UUID coordinatorId);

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
