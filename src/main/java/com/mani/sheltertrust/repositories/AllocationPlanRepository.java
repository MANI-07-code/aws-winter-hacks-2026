package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.AllocationPlan;
import com.mani.sheltertrust.enums.PlanStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface AllocationPlanRepository extends JpaRepository<AllocationPlan, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select plan from AllocationPlan plan where plan.request.id = :requestId and plan.status in :statuses")
    Optional<AllocationPlan> findActiveForUpdate(@Param("requestId") UUID requestId,
                                                @Param("statuses") Collection<PlanStatus> statuses);
}
