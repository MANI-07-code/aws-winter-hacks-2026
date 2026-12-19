package com.mani.sheltertrust.entities;

import com.mani.sheltertrust.enums.TransferStatus;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "resource_transfer",
        uniqueConstraints = {
                @UniqueConstraint(
                        columnNames = {
                                "plan_id", "donor_id", "recipient_id"
                        }
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ResourceTransfer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(nullable = false, updatable = false)
    private UUID id;

    @NotNull(message = "Allocation plan is required")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private AllocationPlan plan;

    @NotNull(message = "Donor shelter is required")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "donor_id", nullable = false)
    private Shelter donor;

    @NotNull(message = "Recipient shelter is required")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_id", nullable = false)
    private Shelter recipient;

    @NotNull(message = "Blanket count is required")
    @Positive(message = "Transfer quantity must be greater than zero")
    @Column(nullable = false)
    private Integer blankets;

    @NotNull(message = "Transfer status is required")
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransferStatus status = TransferStatus.PROPOSED;

    // An outgoing acceptance also certifies that the donor has transport available.
    @Column(name = "donor_accepted_at")
    private Instant donorAcceptedAt;

    @Column(name = "recipient_accepted_at")
    private Instant recipientAcceptedAt;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @AssertTrue(message = "Donor and recipient must be different shelters")
    public boolean isTransferRouteValid() {

        if (donor == null || recipient == null) {
            return true;
        }

        return donor != recipient
                && (donor.getId() == null
                || !donor.getId().equals(recipient.getId()));
    }

    @PrePersist
    @PreUpdate
    public void updateTimestamp() {
        updatedAt = Instant.now();
    }
}