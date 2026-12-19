package com.mani.sheltertrust.entities;

import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.location.DistanceSource;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;
import java.util.Map;

@Entity
@Table(name = "allocation_plan")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AllocationPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(nullable = false, updatable = false)
    private UUID id;

    @NotNull(message = "Assistance request is required")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private AssistanceRequest request;

    @NotNull(message = "Baseline people count is required")
    @PositiveOrZero(message = "Baseline cannot be negative")
    @Column(name = "baseline_people", nullable = false)
    private Integer baselinePeople;

    @Setter(AccessLevel.NONE)
    @NotNull
    @Positive
    @Column(name = "proposal_total_people", nullable = false, updatable = false)
    private Integer proposalTotalPeople;

    @Setter(AccessLevel.NONE)
    @NotNull
    @PositiveOrZero
    @Column(name = "proposal_wheelchair_users", nullable = false, updatable = false)
    private Integer proposalWheelchairUsers;

    @Setter(AccessLevel.NONE)
    @Column(name = "proposal_demand_estimated", nullable = false, updatable = false)
    private boolean proposalDemandEstimated;

    @Enumerated(EnumType.STRING)
    @Column(name = "distance_source", nullable = false, updatable = false, length = 20)
    private DistanceSource distanceSource = DistanceSource.SIMULATED;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "routing_inputs", columnDefinition = "jsonb", updatable = false)
    private Map<String, String> routingInputs;

    @NotNull(message = "Plan status is required")
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PlanStatus status = PlanStatus.PROPOSED;

    @Column(name = "created_at",
            nullable = false,
            updatable = false)
    private Instant createdAt;

    @Column(name = "capacity_protected", nullable = false)
    private boolean capacityProtected;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    public AllocationPlan(AssistanceRequest request, int baselinePeople) {
        this.request = request;
        this.baselinePeople = baselinePeople;
        this.proposalTotalPeople = request.getTotalPeople();
        this.proposalWheelchairUsers = request.getWheelchairUsers();
    }

    @AssertTrue(message = "Invalid plan confirmation timestamp")
    public boolean isConfirmationValid() {

        if (status == null) {
            return true;
        }

        if (status == PlanStatus.CONFIRMED) {
            return confirmedAt != null;
        }

        return confirmedAt == null;
    }

    @PrePersist
    public void onCreate() {
        createdAt = Instant.now();
    }
}