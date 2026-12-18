package com.mani.sheltertrust.entities;

import com.mani.sheltertrust.enums.PlanStatus;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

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

    @NotNull(message = "Plan status is required")
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PlanStatus status = PlanStatus.PROPOSED;

    @Column(name = "created_at",
            nullable = false,
            updatable = false)
    private Instant createdAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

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