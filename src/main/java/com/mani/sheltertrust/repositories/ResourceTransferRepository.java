package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.ResourceTransfer;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.TransferStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ResourceTransferRepository extends JpaRepository<ResourceTransfer, UUID> {
    List<ResourceTransfer> findAllByPlanIdOrderByDonorIdAscRecipientIdAsc(UUID planId);

    @Query("select transfer.plan.id from ResourceTransfer transfer where transfer.id = :id")
    Optional<UUID> findPlanId(@Param("id") UUID id);

    @Query("""
            select transfer.donor.id from ResourceTransfer transfer
            where transfer.id = :id and transfer.plan.id = :planId
            """)
    Optional<UUID> findDonorId(@Param("planId") UUID planId, @Param("id") UUID id);

    @Query("""
            select transfer.recipient.id from ResourceTransfer transfer
            where transfer.id = :id and transfer.plan.id = :planId
            """)
    Optional<UUID> findRecipientId(@Param("planId") UUID planId, @Param("id") UUID id);

    @Query("""
            select transfer from ResourceTransfer transfer join fetch transfer.plan plan
            where (transfer.donor.id = :shelterId or transfer.recipient.id = :shelterId)
                and plan.status in :statuses
            order by plan.createdAt desc, transfer.id
            """)
    List<ResourceTransfer> findDashboardTransfers(@Param("shelterId") UUID shelterId,
                                                  @Param("statuses") Collection<PlanStatus> statuses);

    @Query("""
            select coalesce(sum(transfer.blankets), 0L) from ResourceTransfer transfer
            where transfer.recipient.id = :shelterId and (transfer.status in :statuses
                or (transfer.plan.capacityProtected = true and transfer.status = com.mani.sheltertrust.enums.TransferStatus.PROPOSED))
            """)
    long sumExpectedIncoming(@Param("shelterId") UUID shelterId,
                             @Param("statuses") Collection<TransferStatus> statuses);

    @Query("""
            select count(transfer) > 0 from ResourceTransfer transfer
            where (transfer.donor.id = :shelterId or transfer.recipient.id = :shelterId)
                and (transfer.status in :statuses or (transfer.plan.capacityProtected = true
                    and transfer.plan.status <> com.mani.sheltertrust.enums.PlanStatus.CONFIRMED))
            """)
    boolean hasExecutingTransfers(@Param("shelterId") UUID shelterId,
                                  @Param("statuses") Collection<TransferStatus> statuses);
}
