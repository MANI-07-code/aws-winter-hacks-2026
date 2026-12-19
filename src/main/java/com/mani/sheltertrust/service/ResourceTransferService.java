package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.response.PlanWorkflowResponse;
import com.mani.sheltertrust.entities.Allocation;
import com.mani.sheltertrust.entities.ResourceTransfer;
import com.mani.sheltertrust.entities.ShelterInventory;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.TransferStatus;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.service.PlanWorkflow.Work;
import com.mani.sheltertrust.notification.NotificationService;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

@Service
@Transactional
@Validated
public class ResourceTransferService {
    private final PlanWorkflow workflow;
    private final ShelterService shelters;
    private final NotificationService notifications;

    public ResourceTransferService(PlanWorkflow workflow, ShelterService shelters, NotificationService notifications) {
        this.workflow = workflow;
        this.shelters = shelters;
        this.notifications = notifications;
    }

    public PlanWorkflowResponse dispatch(@NotNull UUID planId, @NotNull UUID transferId, @NotNull UUID coordinatorId) {
        workflow.requireTransferCoordinator(planId, transferId, coordinatorId, true);
        Work work = workflow.load(planId);
        ResourceTransfer transfer = work.transfer(transferId);
        UUID donor = transfer.getDonor().getId();
        workflow.lockShelters(work);
        shelters.lockAndRequireCurrentCoordinator(donor, coordinatorId);

        if (transfer.getStatus() == TransferStatus.IN_TRANSIT || transfer.getStatus() == TransferStatus.DELIVERED) {
            return work.response();
        }
        requireTransition(work, transfer, TransferStatus.INITIATED);

        ShelterInventory source = workflow.lockInventory(work).get(donor);
        int blankets = transfer.getBlankets();
        if (source.getOutgoingHeld() < blankets || source.getBlankets() < (long) source.getBeds() + source.getOutgoingHeld()) {
            throw new InvalidBusinessOperationException("Donor no longer has the required surplus held for dispatch");
        }
        source.setBlankets(source.getBlankets() - blankets);
        source.setOutgoingHeld(source.getOutgoingHeld() - blankets);
        transfer.setStatus(TransferStatus.IN_TRANSIT);
        transfer.setDispatchedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        notifications.transferDispatched(transfer);
        return work.response();
    }

    public PlanWorkflowResponse deliver(@NotNull UUID planId, @NotNull UUID transferId, @NotNull UUID coordinatorId) {
        workflow.requireTransferCoordinator(planId, transferId, coordinatorId, false);
        Work work = workflow.load(planId);
        ResourceTransfer transfer = work.transfer(transferId);
        UUID recipient = transfer.getRecipient().getId();
        workflow.lockShelters(work);
        shelters.lockAndRequireCurrentCoordinator(recipient, coordinatorId);

        if (transfer.getStatus() == TransferStatus.DELIVERED) {
            return work.response();
        }
        requireTransition(work, transfer, TransferStatus.IN_TRANSIT);

        Map<UUID, ShelterInventory> stock = workflow.lockInventory(work);
        ShelterInventory destination = stock.get(recipient);
        Allocation allocation = work.allocations().stream()
                .filter(candidate -> recipient.equals(candidate.getShelter().getId())).findFirst()
                .orElseThrow(() -> new InvalidBusinessOperationException("Transfer has no recipient allocation"));
        int convert = Math.min(transfer.getBlankets(), allocation.getPendingBeds());
        long physical = (long) destination.getBlankets() + transfer.getBlankets();
        if (physical > Integer.MAX_VALUE || (allocation.getApprovedAt() != null
                && destination.getPendingBeds() < allocation.getPendingBeds())) {
            throw new InvalidBusinessOperationException("Recipient stock cannot record the delivery");
        }

        destination.setBlankets((int) physical);
        if (allocation.getApprovedAt() == null) {
            destination.setProtectedBlankets(destination.getProtectedBlankets() + convert);
        } else {
            destination.setPendingBeds(destination.getPendingBeds() - convert);
            destination.setReservedBeds(destination.getReservedBeds() + convert);
        }
        allocation.setPendingBeds(allocation.getPendingBeds() - convert);
        transfer.setStatus(TransferStatus.DELIVERED);
        transfer.setDeliveredAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        work.confirmWhenReady(stock);
        notifications.transferDelivered(transfer, work.plan().getStatus() == PlanStatus.CONFIRMED
                ? work.allocations().stream().mapToLong(Allocation::getPeople).sum() : 0);
        return work.response();
    }

    private static void requireTransition(Work work, ResourceTransfer transfer, TransferStatus expected) {
        boolean executable = work.plan().getStatus() == PlanStatus.APPROVED
                || (work.plan().getStatus() == PlanStatus.PROPOSED && work.plan().isCapacityProtected());
        if (!executable || transfer.getStatus() != expected
                || transfer.getDonorAcceptedAt() == null || transfer.getRecipientAcceptedAt() == null) {
            throw new InvalidBusinessOperationException("Transfer must be " + expected + " under an active protected plan");
        }
    }
}
