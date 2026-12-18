package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.AssistanceRequest;
import com.mani.sheltertrust.enums.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AssistanceRequestRepository extends JpaRepository<AssistanceRequest, UUID> {
    List<AssistanceRequest> findAllByWorkerId(UUID workerId);

    Optional<AssistanceRequest> findByIdAndWorkerId(UUID requestId, UUID workerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select request from AssistanceRequest request where request.id = :requestId")
    Optional<AssistanceRequest> findByIdForPlanning(@Param("requestId") UUID requestId);

    @Query("""
            select worker.role from AssistanceRequest request join request.worker worker
            where request.id = :requestId and worker.id = :workerId
            """)
    Optional<Role> findCurrentOwnerRole(@Param("requestId") UUID requestId, @Param("workerId") UUID workerId);
}
