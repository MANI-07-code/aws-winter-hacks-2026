package com.mani.sheltertrust.entities;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shelter_inventory")
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ShelterInventory {

    @Id
    @Column(name = "shelter_id",
            nullable = false,
            updatable = false)
    private UUID shelterId;

    @NotNull(message = "Shelter is required")
    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shelter_id", nullable = false)
    private Shelter shelter;

    @NotNull(message = "Bed count is required")
    @PositiveOrZero(message = "Beds cannot be negative")
    @Column(nullable = false)
    private Integer beds;

    @NotNull(message = "Blanket count is required")
    @PositiveOrZero(message = "Blankets cannot be negative")
    @Column(nullable = false)
    private Integer blankets;

    @NotNull
    @PositiveOrZero
    @Column(name = "reserved_beds", nullable = false)
    private Integer reservedBeds = 0;

    @NotNull
    @PositiveOrZero
    @Column(name = "pending_beds", nullable = false)
    private Integer pendingBeds = 0;

    @NotNull
    @PositiveOrZero
    @Column(name = "outgoing_held", nullable = false)
    private Integer outgoingHeld = 0;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Transient
    public int getAvailableBeds() {
        return beds - reservedBeds - pendingBeds;
    }

    @Transient
    public int getAvailableBlankets() {
        return blankets - reservedBeds - outgoingHeld;
    }

    @Transient
    public int getUsableCapacity() {
        return Math.min(
                getAvailableBeds(),
                getAvailableBlankets()
        );
    }

    @Transient
    public int getTransferableBlankets() {
        return (int) Math.max(
                0L, (long) blankets - beds - outgoingHeld
        );
    }

    @AssertTrue(message = "Reserved and pending beds cannot exceed bed count")
    public boolean isBedReservationValid() {
        return beds == null || reservedBeds == null || pendingBeds == null
                || (long) reservedBeds + pendingBeds <= beds;
    }

    @AssertTrue(message = "Reserved and held blankets exceed available stock")
    public boolean isBlanketStockValid() {

        if (blankets == null || reservedBeds == null
                || outgoingHeld == null) {
            return true;
        }

        return (long) reservedBeds + outgoingHeld <= blankets;
    }

    @PrePersist
    @PreUpdate
    public void updateTimestamp() {
        updatedAt = Instant.now();
    }
}