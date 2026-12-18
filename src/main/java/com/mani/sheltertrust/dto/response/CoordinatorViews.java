package com.mani.sheltertrust.dto.response;

import com.mani.sheltertrust.dto.response.PlanWorkflowResponse.AllocationCommitment;
import com.mani.sheltertrust.dto.response.PlanWorkflowResponse.TransferProgress;
import com.mani.sheltertrust.enums.PlanStatus;

import java.util.UUID;

public final class CoordinatorViews {
    private CoordinatorViews() {
    }

    public record AllocationItem(UUID planId, PlanStatus planStatus, AllocationCommitment allocation) {
    }

    public record TransferItem(UUID planId, PlanStatus planStatus, TransferProgress transfer) {
    }
}
