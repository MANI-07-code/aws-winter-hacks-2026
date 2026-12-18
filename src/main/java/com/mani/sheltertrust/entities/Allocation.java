package com.mani.sheltertrust.entities;

import com.mani.sheltertrust.location.DistanceSource;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "allocation",
        uniqueConstraints = {
                @UniqueConstraint(
                        columnNames = {"plan_id", "shelter_id"}
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Allocation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(nullable = false, updatable = false)
    private UUID id;

    @NotNull(message = "Allocation plan is required")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private AllocationPlan plan;

    @NotNull(message = "Shelter is required")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shelter_id", nullable = false)
    private Shelter shelter;

    @NotNull(message = "People count is required")
    @Positive(message = "Allocated people must be greater than zero")
    @Column(nullable = false)
    private Integer people;

    @NotNull
    @PositiveOrZero
    @Column(name = "wheelchair_users", nullable = false)
    private Integer wheelchairUsers;

    @PositiveOrZero(message = "Distance cannot be negative")
    @Digits(integer = 7, fraction = 2)
    @Column(name = "distance_km",
            precision = 9,
            scale = 2)
    private BigDecimal distanceKm;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @NotNull
    @PositiveOrZero
    @Column(name = "pending_beds", nullable = false)
    private Integer pendingBeds = 0;

    @AssertTrue(message = "Persist a distance only for simulated allocations")
    public boolean isStoredDistanceValid() {
        return plan == null || (plan.getDistanceSource() == DistanceSource.SIMULATED) == (distanceKm != null);
    }

    @AssertTrue(message = "Pending beds cannot exceed allocated people")
    public boolean isPendingBedsValid() {
        return pendingBeds == null || people == null || pendingBeds <= people;
    }

    @AssertTrue(message = "Wheelchair users cannot exceed allocated people")
    public boolean isWheelchairCountValid() {
        return people == null || wheelchairUsers == null
                || wheelchairUsers <= people;
    }
}