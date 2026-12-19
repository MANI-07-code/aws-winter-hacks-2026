package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.Allocation;
import com.mani.sheltertrust.enums.PlanStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AllocationRepository extends JpaRepository<Allocation, UUID> {
    List<Allocation> findAllByPlanIdOrderByShelterId(UUID planId);

    @Query("select allocation.plan.id from Allocation allocation where allocation.id = :id")
    Optional<UUID> findPlanId(@Param("id") UUID id);

    @Query("""
            select allocation.shelter.id from Allocation allocation
            where allocation.id = :id and allocation.plan.id = :planId
            """)
    Optional<UUID> findShelterId(@Param("planId") UUID planId, @Param("id") UUID id);

    @Query("""
            select allocation from Allocation allocation join fetch allocation.plan plan
            where allocation.shelter.id = :shelterId and plan.status in :statuses
            order by plan.createdAt desc, allocation.id
            """)
    List<Allocation> findDashboardAllocations(@Param("shelterId") UUID shelterId,
                                              @Param("statuses") Collection<PlanStatus> statuses);

    @Query("""
            select count(allocation) > 0 from Allocation allocation
            where allocation.shelter.id = :shelterId and (allocation.plan.status in :statuses
                    or (allocation.plan.capacityProtected = true and allocation.plan.status = com.mani.sheltertrust.enums.PlanStatus.PROPOSED))
                and allocation.wheelchairUsers >= :minimumWheelchairUsers
            """)
    boolean hasCommittedAllocations(@Param("shelterId") UUID shelterId,
                                    @Param("statuses") Collection<PlanStatus> statuses,
                                    @Param("minimumWheelchairUsers") int minimumWheelchairUsers);
}
