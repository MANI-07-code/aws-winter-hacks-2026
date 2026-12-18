package com.mani.sheltertrust.entities;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "assistance_request")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AssistanceRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(nullable = false, updatable = false)
    private UUID id;

    @NotNull(message = "Outreach worker is required")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "worker_id", nullable = false)
    private AppUsers worker;

    @NotBlank(message = "Location is required")
    @Column(nullable = false, columnDefinition = "text")
    private String location;

    private Double latitude;
    private Double longitude;

    @NotNull(message = "Total people count is required")
    @Positive(message = "Total people must be greater than zero")
    @Column(name = "total_people", nullable = false)
    private Integer totalPeople;

    @NotNull(message = "Elderly count is required")
    @PositiveOrZero
    @Column(name = "elderly_count", nullable = false)
    private Integer elderlyCount;

    @NotNull(message = "Wheelchair users count is required")
    @PositiveOrZero
    @Column(name = "wheelchair_users", nullable = false)
    private Integer wheelchairUsers;

    @PositiveOrZero
    @Column(name = "available_vehicles")
    private Integer availableVehicles;

    @Column(name = "additional_notes",
            columnDefinition = "text")
    private String additionalNotes;

    @Column(name = "created_at",
            nullable = false,
            updatable = false)
    private Instant createdAt;

    @AssertTrue(message = "Elderly count cannot exceed total people")
    public boolean isElderlyCountValid() {
        return elderlyCount == null || totalPeople == null
                || elderlyCount <= totalPeople;
    }

    @AssertTrue(message = "Wheelchair users cannot exceed total people")
    public boolean isWheelchairCountValid() {
        return wheelchairUsers == null || totalPeople == null
                || wheelchairUsers <= totalPeople;
    }

    @PrePersist
    public void onCreate() {
        createdAt = Instant.now();
    }
}