package com.mani.sheltertrust.entities;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shelter")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Shelter {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(nullable = false, updatable = false)
    private UUID id;

    @NotBlank(message = "Shelter name is required")
    @Column(nullable = false)
    private String name;

    @NotBlank(message = "Shelter location is required")
    @Column(nullable = false)
    private String location;

    private Double latitude;
    private Double longitude;

    @NotNull(message = "Water availability is required")
    @Column(name = "has_water", nullable = false)
    private Boolean hasWater;

    @NotNull(message = "Toilet availability is required")
    @Column(name = "has_toilets", nullable = false)
    private Boolean hasToilets;

    @NotNull(message = "Wheelchair accessibility is required")
    @Column(name = "wheelchair_accessible", nullable = false)
    private Boolean wheelchairAccessible;

    @NotNull(message = "Coordinator is required")
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "coordinator_id",
            nullable = false,
            unique = true)
    private AppUsers coordinator;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    public void updateTimestamp() {
        updatedAt = Instant.now();
    }
}