package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.AllocationPlan;
import com.mani.sheltertrust.enums.PlanStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AllocationPlanRepository extends JpaRepository<AllocationPlan, UUID> {
    boolean existsByRequestIdAndCapacityProtectedTrueAndStatus(UUID requestId, PlanStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select plan from AllocationPlan plan where plan.id = :planId")
    Optional<AllocationPlan> findByIdForUpdate(@Param("planId") UUID planId);

    @Query("select plan.request.id from AllocationPlan plan where plan.id = :planId")
    Optional<UUID> findRequestId(@Param("planId") UUID planId);

    @Query("select plan.id from AllocationPlan plan where plan.request.id = :requestId and plan.status in :statuses")
    Optional<UUID> findActiveId(@Param("requestId") UUID requestId, @Param("statuses") Collection<PlanStatus> statuses);

    List<AllocationPlan> findAllByRequestIdOrderByCreatedAtDescIdAsc(UUID requestId);

    Optional<AllocationPlan> findByIdAndRequestWorkerId(UUID planId, UUID workerId);
}
