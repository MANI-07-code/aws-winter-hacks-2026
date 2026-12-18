package com.mani.sheltertrust.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.TransferStatus;
import com.mani.sheltertrust.location.DistanceSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record AllocationPlanResponse(
        UUID assistanceRequestId,
        UUID allocationPlanId,
        PlanStatus status,
        int totalPeople,
        int baselinePeople,
        int projectedAccommodatedPeople,
        int additionalAccommodatedPeople,
        int unmetDemand,
        int unmetWheelchairRequirements,
        BigDecimal accommodationCoveragePercent,
        List<ShelterAllocation> allocations,
        List<ProposedTransfer> transfers,
        DistanceSource distanceSource
) {
    public AllocationPlanResponse {
        allocations = List.copyOf(allocations);
        transfers = List.copyOf(transfers);
    }

    @JsonProperty("distanceAttributionUrl")
    public String distanceAttributionUrl() {
        return distanceSource == DistanceSource.AWS_ROAD ? DistanceSource.AWS_ATTRIBUTION : null;
    }

    public record ShelterAllocation(UUID shelterId, String shelterName, int people, int wheelchairUsers,
                                    BigDecimal distanceKm) {
    }

    public record ProposedTransfer(UUID donorId, String donorName, UUID recipientId, String recipientName,
                                   int blankets, TransferStatus status) {
    }
}
