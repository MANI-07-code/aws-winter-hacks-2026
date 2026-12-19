package com.mani.sheltertrust.dto.response;

public record AllocationPlanDetails(AllocationPlanResponse projection, PlanWorkflowResponse workflow,
                                    int physicallyBackedAccommodation, int pendingAccommodation,
                                    int currentTotalPeople, int currentWheelchairUsers,
                                    boolean proposalDemandEstimated, boolean routingInputsCurrent, java.util.Map<java.util.UUID, ShelterCoordinates> shelterCoordinates) {
    public record ShelterCoordinates(Double latitude, Double longitude) {}
}
