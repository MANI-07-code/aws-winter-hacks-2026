package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.Allocation;
import com.mani.sheltertrust.enums.PlanStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AllocationRepository extends JpaRepository<Allocation, UUID> {
    List<Allocation> findAllByPlanIdOrderByShelterId(UUID planId);

    @Query("""
            select count(allocation) > 0 from Allocation allocation
            where allocation.shelter.id = :shelterId and allocation.plan.status in :statuses
                and allocation.wheelchairUsers >= :minimumWheelchairUsers
            """)
    boolean hasCommittedAllocations(@Param("shelterId") UUID shelterId,
                                    @Param("statuses") Collection<PlanStatus> statuses,
                                    @Param("minimumWheelchairUsers") int minimumWheelchairUsers);
}
