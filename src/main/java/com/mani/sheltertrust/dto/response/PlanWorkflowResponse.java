package com.mani.sheltertrust.dto.response;

import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.TransferStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PlanWorkflowResponse(
        UUID planId,
        PlanStatus status,
        Instant confirmedAt,
        Instant createdAt,
        Instant approvedAt,
        boolean capacityProtected,
        List<AllocationCommitment> allocations,
        List<TransferProgress> transfers,
        List<PendingApproval> pendingApprovals
) {
    public record AllocationCommitment(UUID allocationId, UUID shelterId, int people, int wheelchairUsers,
                                       Instant acceptedAt, int pendingBeds, int reservedBeds, boolean committed) {
    }

    public record TransferProgress(UUID transferId, UUID donorId, UUID recipientId, int blankets,
                                   TransferStatus status, Instant donorAcceptedAt, Instant recipientAcceptedAt,
                                   boolean transportationConfirmed, String donorName, String recipientName,
                                   Instant dispatchedAt, Instant deliveredAt) {
    }

    public record PendingApproval(ApprovalKind kind, UUID itemId, UUID shelterId) {
    }

    public enum ApprovalKind {
        ALLOCATION,
        INCOMING_TRANSFER,
        OUTGOING_TRANSFER
    }
}
