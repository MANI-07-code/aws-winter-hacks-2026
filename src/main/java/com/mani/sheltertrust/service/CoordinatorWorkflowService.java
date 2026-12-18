package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.response.CoordinatorViews.AllocationItem;
import com.mani.sheltertrust.dto.response.CoordinatorViews.TransferItem;
import com.mani.sheltertrust.dto.response.PlanWorkflowResponse;
import com.mani.sheltertrust.entities.Shelter;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.repositories.AllocationRepository;
import com.mani.sheltertrust.repositories.ResourceTransferRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class CoordinatorWorkflowService {
    private static final Set<PlanStatus> VISIBLE = Set.of(PlanStatus.PROPOSED, PlanStatus.APPROVED, PlanStatus.CONFIRMED);

    private final ShelterService shelters;
    private final AllocationRepository allocations;
    private final ResourceTransferRepository transfers;
    private final AllocationApprovalService approvals;
    private final ResourceTransferService execution;

    public CoordinatorWorkflowService(ShelterService shelters, AllocationRepository allocations,
                                      ResourceTransferRepository transfers, AllocationApprovalService approvals,
                                      ResourceTransferService execution) {
        this.shelters = shelters;
        this.allocations = allocations;
        this.transfers = transfers;
        this.approvals = approvals;
        this.execution = execution;
    }

    @Transactional(readOnly = true)
    public List<AllocationItem> allocations(UUID coordinator) {
        return shelters.findCurrentShelter(coordinator).map(Shelter::getId)
                .map(id -> allocations.findDashboardAllocations(id, VISIBLE).stream()
                        .map(row -> new AllocationItem(row.getPlan().getId(), row.getPlan().getStatus(),
                                PlanWorkflow.allocationCommitment(row, row.getPlan().getStatus()))).toList())
                .orElseGet(List::of);
    }

    @Transactional(readOnly = true)
    public List<TransferItem> transfers(UUID coordinator) {
        return shelters.findCurrentShelter(coordinator).map(Shelter::getId)
                .map(id -> transfers.findDashboardTransfers(id, VISIBLE).stream()
                        .map(row -> new TransferItem(row.getPlan().getId(), row.getPlan().getStatus(),
                                PlanWorkflow.transferProgress(row))).toList())
                .orElseGet(List::of);
    }

    // Resolve the plan without locking. The mutation service checks ownership before and after locking.
    public AllocationItem acceptAllocation(UUID allocation, UUID actor) {
        UUID plan = allocations.findPlanId(allocation)
                .orElseThrow(() -> new ResourceNotFoundException("Allocation not found"));
        PlanWorkflowResponse result = approvals.acceptAllocation(plan, allocation, actor);
        var row = result.allocations().stream().filter(item -> item.allocationId().equals(allocation))
                .findFirst().orElseThrow();
        return new AllocationItem(plan, result.status(), row);
    }

    public TransferItem acceptIncoming(UUID transfer, UUID actor) {
        return transferItem(transfer, approvals.acceptIncomingTransfer(planOf(transfer), transfer, actor));
    }

    public TransferItem acceptOutgoing(UUID transfer, UUID actor, boolean transportationAvailable) {
        return transferItem(transfer, approvals.acceptOutgoingTransfer(planOf(transfer), transfer, actor,
                transportationAvailable));
    }

    public TransferItem dispatch(UUID transfer, UUID actor) {
        return transferItem(transfer, execution.dispatch(planOf(transfer), transfer, actor));
    }

    public TransferItem deliver(UUID transfer, UUID actor) {
        return transferItem(transfer, execution.deliver(planOf(transfer), transfer, actor));
    }

    private UUID planOf(UUID transfer) {
        return transfers.findPlanId(transfer)
                .orElseThrow(() -> new ResourceNotFoundException("Transfer not found"));
    }

    private static TransferItem transferItem(UUID transfer, PlanWorkflowResponse result) {
        var row = result.transfers().stream().filter(item -> item.transferId().equals(transfer))
                .findFirst().orElseThrow();
        return new TransferItem(result.planId(), result.status(), row);
    }
}
