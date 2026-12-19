package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.response.PlanWorkflowResponse;
import com.mani.sheltertrust.dto.response.PlanWorkflowResponse.AllocationCommitment;
import com.mani.sheltertrust.dto.response.PlanWorkflowResponse.ApprovalKind;
import com.mani.sheltertrust.dto.response.PlanWorkflowResponse.PendingApproval;
import com.mani.sheltertrust.dto.response.PlanWorkflowResponse.TransferProgress;
import com.mani.sheltertrust.entities.Allocation;
import com.mani.sheltertrust.entities.AllocationPlan;
import com.mani.sheltertrust.entities.AssistanceRequest;
import com.mani.sheltertrust.entities.ResourceTransfer;
import com.mani.sheltertrust.entities.Shelter;
import com.mani.sheltertrust.entities.ShelterInventory;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.TransferStatus;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.repositories.AllocationPlanRepository;
import com.mani.sheltertrust.repositories.AllocationRepository;
import com.mani.sheltertrust.repositories.AssistanceRequestRepository;
import com.mani.sheltertrust.repositories.ResourceTransferRepository;
import com.mani.sheltertrust.location.RoutingLocation;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Objects;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

@Component
class PlanWorkflow {
    private final AssistanceRequestRepository requests;
    private final AllocationPlanRepository plans;
    private final AllocationRepository allocations;
    private final ResourceTransferRepository transfers;
    private final ShelterService shelters;
    private final ShelterInventoryService inventory;
    private final EntityManager entityManager;

    PlanWorkflow(AssistanceRequestRepository requests, AllocationPlanRepository plans, AllocationRepository allocations,
                 ResourceTransferRepository transfers, ShelterService shelters,
                 ShelterInventoryService inventory, EntityManager entityManager) {
        this.requests = requests;
        this.plans = plans;
        this.allocations = allocations;
        this.transfers = transfers;
        this.shelters = shelters;
        this.inventory = inventory;
        this.entityManager = entityManager;
    }

    AssistanceRequest lockRequest(UUID requestId) {
        WorkflowLockOrder.beforeLock(WorkflowLockOrder.Row.REQUEST, requestId);
        AssistanceRequest request = requests.findByIdForPlanning(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Assistance request not found: " + requestId));
        entityManager.refresh(request);
        return request;
    }

    AllocationPlan lockPlan(UUID planId, UUID requestId) {
        WorkflowLockOrder.beforeLock(WorkflowLockOrder.Row.PLAN, planId);
        AllocationPlan plan = plans.findByIdForUpdate(planId)
                .orElseThrow(() -> new ResourceNotFoundException("Allocation plan not found: " + planId));
        entityManager.refresh(plan);
        if (!requestId.equals(plan.getRequest().getId())) {
            throw new InvalidBusinessOperationException("The allocation plan no longer belongs to this request");
        }
        return plan;
    }

    void requireAllocationCoordinator(UUID planId, UUID allocationId, UUID actorId) {
        UUID shelterId = allocations.findShelterId(planId, allocationId)
                .orElseThrow(() -> new ResourceNotFoundException("Allocation not found in this plan: " + allocationId));
        shelters.requireCurrentCoordinator(shelterId, actorId);
    }

    void requireTransferCoordinator(UUID planId, UUID transferId, UUID actorId, boolean donor) {
        UUID shelterId = (donor ? transfers.findDonorId(planId, transferId) : transfers.findRecipientId(planId, transferId))
                .orElseThrow(() -> new ResourceNotFoundException("Transfer not found in this plan: " + transferId));
        shelters.requireCurrentCoordinator(shelterId, actorId);
    }

    void requireEditableLocation(UUID requestId) {
        if (plans.existsByRequestIdAndCapacityProtectedTrueAndStatus(requestId, PlanStatus.PROPOSED)) {
            throw new InvalidBusinessOperationException("Location is locked while approvals are in progress");
        }
    }

    Work read(UUID planId) {
        return read(plans.findById(planId)
                .orElseThrow(() -> new ResourceNotFoundException("Allocation plan not found: " + planId)));
    }

    Work load(UUID planId) {
        UUID requestId = plans.findRequestId(planId)
                .orElseThrow(() -> new ResourceNotFoundException("Allocation plan not found: " + planId));
        AssistanceRequest request = lockRequest(requestId);
        AllocationPlan plan = lockPlan(planId, requestId);
        List<Allocation> placements = allocations.findAllByPlanIdOrderByShelterId(planId);
        List<ResourceTransfer> routes = transfers.findAllByPlanIdOrderByDonorIdAscRecipientIdAsc(planId);
        placements.forEach(entityManager::refresh);
        routes.forEach(entityManager::refresh);
        return new Work(request, plan, placements, routes);
    }

    Work read(AllocationPlan plan) {
        return new Work(plan.getRequest(), plan, allocations.findAllByPlanIdOrderByShelterId(plan.getId()),
                transfers.findAllByPlanIdOrderByDonorIdAscRecipientIdAsc(plan.getId()));
    }

    static AllocationCommitment allocationCommitment(Allocation row, PlanStatus status) {
        boolean committed = status == PlanStatus.APPROVED || status == PlanStatus.CONFIRMED
                || (row.getPlan().isCapacityProtected() && row.getApprovedAt() != null);
        return new AllocationCommitment(row.getId(), row.getShelter().getId(), row.getPeople(),
                row.getWheelchairUsers(), row.getApprovedAt(), committed ? row.getPendingBeds() : 0,
                committed ? row.getPeople() - row.getPendingBeds() : 0, committed);
    }

    static TransferProgress transferProgress(ResourceTransfer row) {
        return new TransferProgress(row.getId(), row.getDonor().getId(), row.getRecipient().getId(),
                row.getBlankets(), row.getStatus(), row.getDonorAcceptedAt(), row.getRecipientAcceptedAt(),
                row.getDonorAcceptedAt() != null, row.getDonor().getName(), row.getRecipient().getName(),
                row.getDispatchedAt(), row.getDeliveredAt());
    }

    // After request and plan locks, take shelter locks and then inventory locks in UUID order.
    Map<UUID, Shelter> lockShelters(Work work) {
        Map<UUID, Shelter> locked = new TreeMap<>();
        for (UUID id : work.shelterIds()) {
            locked.put(id, shelters.lockShelter(id));
        }
        return locked;
    }

    Map<UUID, ShelterInventory> lockInventory(Work work) {
        Map<UUID, ShelterInventory> locked = new TreeMap<>();
        for (UUID id : work.shelterIds()) {
            locked.put(id, inventory.lockInventory(id));
        }
        return locked;
    }

    record Work(AssistanceRequest request, AllocationPlan plan, List<Allocation> allocations, List<ResourceTransfer> transfers) {
        boolean routingMatches(Map<UUID, Shelter> participants) {
            var saved = plan.getRoutingInputs();
            var origin = new RoutingLocation(request.getLocation(), request.getLatitude(), request.getLongitude());
            return saved != null && Objects.equals(saved.get("request"), origin.snapshot())
                    && participants.entrySet().stream().allMatch(entry -> {
                        Shelter shelter = entry.getValue();
                        var location = new RoutingLocation(shelter.getLocation(), shelter.getLatitude(), shelter.getLongitude());
                        return Objects.equals(saved.get(entry.getKey().toString()), location.snapshot());
                    });
        }

        boolean routingMatches() {
            Map<UUID, Shelter> participants = new HashMap<>();
            allocations.forEach(row -> participants.put(row.getShelter().getId(), row.getShelter()));
            transfers.forEach(row -> {
                participants.put(row.getDonor().getId(), row.getDonor());
                participants.put(row.getRecipient().getId(), row.getRecipient());
            });
            return routingMatches(participants);
        }

        TreeSet<UUID> shelterIds() {
            TreeSet<UUID> ids = new TreeSet<>();
            allocations.forEach(allocation -> ids.add(allocation.getShelter().getId()));
            for (ResourceTransfer transfer : transfers) {
                ids.add(transfer.getDonor().getId());
                ids.add(transfer.getRecipient().getId());
            }
            return ids;
        }

        Allocation allocation(UUID id) {
            return allocations.stream().filter(allocation -> id.equals(allocation.getId())).findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("Allocation not found in this plan: " + id));
        }

        ResourceTransfer transfer(UUID id) {
            return transfers.stream().filter(transfer -> id.equals(transfer.getId())).findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("Transfer not found in this plan: " + id));
        }

        List<PendingApproval> pendingApprovals() {
            if (plan.getStatus() != PlanStatus.PROPOSED) {
                return List.of();
            }
            List<PendingApproval> pending = new ArrayList<>();
            for (Allocation allocation : allocations) {
                if (allocation.getApprovedAt() == null) {
                    pending.add(new PendingApproval(ApprovalKind.ALLOCATION, allocation.getId(),
                            allocation.getShelter().getId()));
                }
            }
            for (ResourceTransfer transfer : transfers) {
                if (transfer.getRecipientAcceptedAt() == null) {
                    pending.add(new PendingApproval(ApprovalKind.INCOMING_TRANSFER, transfer.getId(),
                            transfer.getRecipient().getId()));
                }
                if (transfer.getDonorAcceptedAt() == null) {
                    pending.add(new PendingApproval(ApprovalKind.OUTGOING_TRANSFER, transfer.getId(),
                            transfer.getDonor().getId()));
                }
            }
            return List.copyOf(pending);
        }

        void confirmWhenReady(Map<UUID, ShelterInventory> inventory) {
            if (plan.getStatus() != PlanStatus.APPROVED || transfers.stream().anyMatch(transfer -> transfer.getStatus() != TransferStatus.DELIVERED)) {
                return;
            }
            for (Allocation allocation : allocations) {
                ShelterInventory stock = inventory.get(allocation.getShelter().getId());
                if (allocation.getPendingBeds() != 0 || stock.getReservedBeds() < allocation.getPeople()) {
                    throw new InvalidBusinessOperationException("Plan beds and physical blankets are not fully committed");
                }
            }
            if (inventory.values().stream().anyMatch(stock -> !stock.isBedReservationValid() || !stock.isBlanketStockValid())) {
                throw new InvalidBusinessOperationException("Inventory commitments are inconsistent");
            }
            plan.setStatus(PlanStatus.CONFIRMED);
            plan.setConfirmedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        }

        private Instant approvalTime() {
            if (plan.getStatus() != PlanStatus.APPROVED && plan.getStatus() != PlanStatus.CONFIRMED) {
                return null;
            }
            var times = new ArrayList<Instant>();
            allocations.forEach(row -> times.add(row.getApprovedAt()));
            transfers.forEach(row -> {
                times.add(row.getDonorAcceptedAt());
                times.add(row.getRecipientAcceptedAt());
            });
            return times.contains(null) ? null : times.stream().max(Instant::compareTo).orElse(null);
        }

        PlanWorkflowResponse response() {
            List<AllocationCommitment> commitments = allocations.stream()
                    .map(allocation -> allocationCommitment(allocation, plan.getStatus())).toList();
            List<TransferProgress> progress = transfers.stream().map(PlanWorkflow::transferProgress).toList();
            return new PlanWorkflowResponse(plan.getId(), plan.getStatus(), plan.getConfirmedAt(), plan.getCreatedAt(), approvalTime(), plan.isCapacityProtected(), commitments,
                    progress, pendingApprovals());
        }
    }
}
