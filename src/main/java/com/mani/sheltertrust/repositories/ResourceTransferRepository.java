package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.ResourceTransfer;
import com.mani.sheltertrust.enums.TransferStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ResourceTransferRepository extends JpaRepository<ResourceTransfer, UUID> {
    List<ResourceTransfer> findAllByPlanIdOrderByDonorIdAscRecipientIdAsc(UUID planId);

    @Query("""
            select coalesce(sum(transfer.blankets), 0L) from ResourceTransfer transfer
            where transfer.recipient.id = :shelterId and transfer.status in :statuses
            """)
    long sumExpectedIncoming(@Param("shelterId") UUID shelterId,
                             @Param("statuses") Collection<TransferStatus> statuses);

    @Query("""
            select count(transfer) > 0 from ResourceTransfer transfer
            where (transfer.donor.id = :shelterId or transfer.recipient.id = :shelterId)
                and transfer.status in :statuses
            """)
    boolean hasExecutingTransfers(@Param("shelterId") UUID shelterId,
                                  @Param("statuses") Collection<TransferStatus> statuses);
}
