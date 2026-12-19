package com.mani.sheltertrust.dto.response;

import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.enums.TransferStatus;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class AdminMonitoring {
    private AdminMonitoring() { }

    public record Summary(long registeredShelters, long outreachWorkers, long coordinators, long assistanceRequests,
                          Long occupiedBeds, long reservedBeds, long pendingBeds, long totalTransfers,
                          long completedTransfers, long activeTransfers) { }

    public record Page<T>(List<T> records, int page, boolean hasNext) { }

    public record UserRow(UUID id, String displayName, String email, String phoneNumber, Role role,
                          OffsetDateTime createdAt, UUID shelterId, String shelterName) { }

    public record ShelterRow(UUID id, String name, String location, Double latitude, Double longitude,
                             boolean hasWater, boolean hasToilets, boolean wheelchairAccessible,
                             UUID coordinatorId, String coordinatorName, OffsetDateTime updatedAt,
                             Integer beds, Integer blankets, Integer reservedBeds, Integer pendingBeds,
                             Integer outgoingHeld, Integer protectedBeds, Integer protectedBlankets,
                             Integer protectedSurplus, OffsetDateTime inventoryUpdatedAt) { }

    public enum RequestStatus { AWAITING_PLAN, PROPOSED, APPROVED, CONFIRMED }

    public record RequestRow(UUID id, UUID workerId, String requesterName, String location, Double latitude,
                             Double longitude, int totalPeople, int elderlyCount, int wheelchairUsers,
                             Integer availableVehicles, RequestStatus status, OffsetDateTime createdAt) { }

    public record PlanRow(UUID id, UUID requestId, PlanStatus status, int baselinePeople, int proposalTotalPeople,
                          int proposalWheelchairUsers, boolean proposalDemandEstimated,
                          OffsetDateTime createdAt, OffsetDateTime confirmedAt) { }

    public record AccommodationRow(UUID id, UUID planId, UUID requestId, UUID shelterId, String shelterName,
                                   String requesterName, int people, int wheelchairUsers, PlanStatus planStatus,
                                   OffsetDateTime approvedAt, int backedBeds, int pendingBeds, OffsetDateTime createdAt) { }

    public enum TransferFilter { ACTIVE, PROPOSED, INITIATED, IN_TRANSIT, DELIVERED, REJECTED, SUPERSEDED }

    public enum Direction { INCOMING, OUTGOING }

    public record TransferRow(UUID id, UUID planId, UUID requestId, UUID donorId, String donorName, UUID recipientId,
                              String recipientName, int blankets, TransferStatus status, PlanStatus planStatus,
                              boolean transportationConfirmed, OffsetDateTime donorAcceptedAt,
                              OffsetDateTime recipientAcceptedAt, OffsetDateTime dispatchedAt,
                              OffsetDateTime deliveredAt, OffsetDateTime updatedAt) { }
}
