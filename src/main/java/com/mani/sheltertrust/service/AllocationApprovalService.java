package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.response.PlanWorkflowResponse;
import com.mani.sheltertrust.entities.Allocation;
import com.mani.sheltertrust.entities.AssistanceRequest;
import com.mani.sheltertrust.entities.ResourceTransfer;
import com.mani.sheltertrust.entities.Shelter;
import com.mani.sheltertrust.entities.ShelterInventory;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.enums.TransferStatus;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.UnauthorizedOperationException;
import com.mani.sheltertrust.repositories.AssistanceRequestRepository;
import com.mani.sheltertrust.service.PlanWorkflow.Work;
import com.mani.sheltertrust.location.LocationFailure;
import com.mani.sheltertrust.notification.NotificationService;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

@Service
@Transactional
@Validated
public class AllocationApprovalService {
    private final PlanWorkflow workflow;
    private final ShelterService shelters;
    private final ShelterInventoryService inventory;
    private final AssistanceRequestRepository requests;
    private final NotificationService notifications;

    public AllocationApprovalService(PlanWorkflow workflow, ShelterService shelters,
                                     ShelterInventoryService inventory, AssistanceRequestRepository requests,
                                     NotificationService notifications) {
        this.workflow = workflow;
        this.shelters = shelters;
        this.inventory = inventory;
        this.requests = requests;
        this.notifications = notifications;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PlanWorkflowResponse getWorkflow(@NotNull UUID planId, @NotNull UUID actorId) {
        Work work = workflow.read(planId);
        if (requests.findCurrentOwnerRole(work.request().getId(), actorId).orElse(null) != Role.OUTREACH_WORKER
                && work.shelterIds().stream().noneMatch(id -> shelters.isCurrentCoordinator(id, actorId))) {
            throw new UnauthorizedOperationException("Only the request owner or an involved coordinator can view this plan");
        }
        return work.response();
    }

    public PlanWorkflowResponse acceptAllocation(@NotNull UUID planId, @NotNull UUID allocationId,
                                                 @NotNull UUID coordinatorId) {
        workflow.requireAllocationCoordinator(planId, allocationId, coordinatorId);
        Work work = workflow.load(planId);
        Allocation allocation = work.allocation(allocationId);
        return accept(work, allocation.getShelter().getId(), coordinatorId,
                allocation, allocation.getApprovedAt(), allocation::setApprovedAt);
    }

    public PlanWorkflowResponse acceptIncomingTransfer(@NotNull UUID planId, @NotNull UUID transferId,
                                                       @NotNull UUID coordinatorId) {
        workflow.requireTransferCoordinator(planId, transferId, coordinatorId, false);
        Work work = workflow.load(planId);
        ResourceTransfer transfer = work.transfer(transferId);
        return accept(work, transfer.getRecipient().getId(), coordinatorId,
                null, transfer.getRecipientAcceptedAt(), transfer::setRecipientAcceptedAt);
    }

    public PlanWorkflowResponse acceptOutgoingTransfer(@NotNull UUID planId, @NotNull UUID transferId,
                                                       @NotNull UUID coordinatorId, boolean transportationAvailable) {
        workflow.requireTransferCoordinator(planId, transferId, coordinatorId, true);
        Work work = workflow.load(planId);
        ResourceTransfer transfer = work.transfer(transferId);
        return accept(work, transfer.getDonor().getId(), coordinatorId, null, transfer.getDonorAcceptedAt(), acceptedAt -> {
            if (!transportationAvailable) {
                throw new InvalidBusinessOperationException("Confirm transportation before accepting the outgoing transfer");
            }
            transfer.setDonorAcceptedAt(acceptedAt);
        });
    }

    private PlanWorkflowResponse accept(Work work, UUID shelterId, UUID coordinatorId,
                                        Allocation acceptedAllocation, Instant alreadyAccepted,
                                        Consumer<Instant> recordAcceptance) {
        Map<UUID, Shelter> locked = workflow.lockShelters(work);
        shelters.lockAndRequireCurrentCoordinator(shelterId, coordinatorId);
        if (work.plan().getStatus() == PlanStatus.SUPERSEDED) {
            throw new InvalidBusinessOperationException("A superseded plan cannot be accepted");
        }
        if (work.plan().getStatus() == PlanStatus.PROPOSED && !work.routingMatches(locked)) {
            throw new LocationFailure(LocationFailure.Kind.LOCATION_STALE,
                    "The proposal has missing or changed locations. Generate a new proposal.");
        }
        if (alreadyAccepted != null) {
            return work.response();
        }
        if (work.plan().getStatus() != PlanStatus.PROPOSED) {
            throw new InvalidBusinessOperationException("Only a proposed plan can collect acceptances");
        }

        // Use PostgreSQL timestamp precision for both the first response and retries.
        recordAcceptance.accept(Instant.now().truncatedTo(ChronoUnit.MICROS));
        // A single transfer signature is conditional. The first effective decision protects
        // the complete feasible plan, including participants still awaiting approval.
        boolean first = !work.plan().isCapacityProtected();
        if (acceptedAllocation == null && work.transfers().stream().noneMatch(AllocationApprovalService::ready)) {
            return work.response();
        }
        Map<UUID, ShelterInventory> stock = workflow.lockInventory(work);
        long people = validate(work, locked);
        if (first) {
            protectCapacity(work, locked, stock);
            work.plan().setCapacityProtected(true);
        }
        for (Allocation row : work.allocations()) {
            if (row.getApprovedAt() != null && (first || row == acceptedAllocation)) {
                commitAccommodation(row, stock.get(row.getShelter().getId()));
            }
        }
        for (ResourceTransfer route : work.transfers()) {
            if (ready(route)) {
                ShelterInventory donor = stock.get(route.getDonor().getId());
                int quantity = route.getBlankets();
                donor.setProtectedSurplus(donor.getProtectedSurplus() - quantity);
                donor.setOutgoingHeld(donor.getOutgoingHeld() + quantity);
                route.setStatus(TransferStatus.INITIATED);
            }
        }
        if (work.pendingApprovals().isEmpty()) {
            work.plan().setStatus(PlanStatus.APPROVED);
            work.confirmWhenReady(stock);
            notifications.planApproved(work.plan(), people);
        }
        return work.response();
    }

    private static boolean ready(ResourceTransfer route) {
        return route.getStatus() == TransferStatus.PROPOSED
                && route.getDonorAcceptedAt() != null && route.getRecipientAcceptedAt() != null;
    }

    private static long validate(Work work, Map<UUID, Shelter> locked) {
        long people = 0;
        long wheelchair = 0;
        for (Allocation allocation : work.allocations()) {
            UUID shelterId = allocation.getShelter().getId();
            people += allocation.getPeople();
            wheelchair += allocation.getWheelchairUsers();
            if (allocation.getWheelchairUsers() > 0 && !locked.get(shelterId).getWheelchairAccessible()) {
                throw new InvalidBusinessOperationException("Wheelchair accessibility has changed at shelter " + shelterId);
            }
        }
        AssistanceRequest request = work.request();
        if (people == 0 || people > request.getTotalPeople() || people < work.plan().getBaselinePeople()
                || wheelchair > request.getWheelchairUsers()
                || people - wheelchair > (long) request.getTotalPeople() - request.getWheelchairUsers()) {
            throw new InvalidBusinessOperationException("Plan allocations no longer match the assistance request");
        }
        return people;
    }

    private void protectCapacity(Work work, Map<UUID, Shelter> locked, Map<UUID, ShelterInventory> stock) {
        Map<UUID, Allocation> byShelter = new HashMap<>();
        work.allocations().forEach(row -> byShelter.put(row.getShelter().getId(), row));
        Map<UUID, Long> outgoing = new HashMap<>();
        Map<UUID, Long> incoming = new HashMap<>();
        for (ResourceTransfer transfer : work.transfers()) {
            UUID donor = transfer.getDonor().getId();
            UUID recipient = transfer.getRecipient().getId();
            if (transfer.getStatus() != TransferStatus.PROPOSED || !byShelter.containsKey(recipient)) {
                throw new InvalidBusinessOperationException("Proposed transfer must supply a shelter allocation");
            }
            outgoing.merge(donor, (long) transfer.getBlankets(), Long::sum);
            incoming.merge(recipient, (long) transfer.getBlankets(), Long::sum);
        }

        for (var entry : locked.entrySet()) {
            UUID shelterId = entry.getKey();
            Shelter shelter = entry.getValue();
            ShelterInventory capacity = stock.get(shelterId);
            long owed = outgoing.getOrDefault(shelterId, 0L);
            long expected = incoming.getOrDefault(shelterId, 0L);
            Allocation allocation = byShelter.get(shelterId);
            if ((allocation != null || expected > 0) && (!shelter.getHasWater() || !shelter.getHasToilets())) {
                throw new InvalidBusinessOperationException("Required facilities are unavailable at shelter " + shelterId);
            }
            if (owed > capacity.getTransferableBlankets()) {
                throw new InvalidBusinessOperationException("Insufficient transferable blankets at shelter " + shelterId);
            }
            if (expected > 0) {
                inventory.requireRoomForIncoming(shelterId, capacity.getBlankets(), expected);
            }
            if (allocation != null) {
                reserve(allocation, capacity, (int) owed, expected);
            }
            if (owed > 0) {
                capacity.setProtectedSurplus(capacity.getProtectedSurplus() + (int) owed);
            }
        }
    }

    private static void reserve(Allocation allocation, ShelterInventory stock, int outgoing, long incoming) {
        if (allocation.getPeople() > stock.getAvailableBeds()) {
            throw new InvalidBusinessOperationException("Insufficient uncommitted beds at shelter " + stock.getShelterId());
        }
        int backed = Math.min(allocation.getPeople(), stock.getAvailableBlankets() - outgoing);
        int pending = allocation.getPeople() - backed;
        if (pending > incoming) {
            throw new InvalidBusinessOperationException("Insufficient blankets for allocation at shelter " + stock.getShelterId());
        }
        // Per-allocation shortage also identifies how much protected stock belongs to
        // this plan. Only approved allocations contribute to inventory pending beds.
        allocation.setPendingBeds(pending);
        stock.setProtectedBeds(stock.getProtectedBeds() + allocation.getPeople());
        stock.setProtectedBlankets(stock.getProtectedBlankets() + backed);
    }

    private static void commitAccommodation(Allocation allocation, ShelterInventory stock) {
        int pending = allocation.getPendingBeds();
        int backed = allocation.getPeople() - pending;
        stock.setProtectedBeds(stock.getProtectedBeds() - allocation.getPeople());
        stock.setProtectedBlankets(stock.getProtectedBlankets() - backed);
        stock.setPendingBeds(stock.getPendingBeds() + pending);
        stock.setReservedBeds(stock.getReservedBeds() + backed);
    }
}
