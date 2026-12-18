package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.request.ShelterRequest;
import com.mani.sheltertrust.dto.response.ShelterAvailabilityResponse;
import com.mani.sheltertrust.dto.response.ShelterResponse;
import com.mani.sheltertrust.service.ShelterInventoryService;
import com.mani.sheltertrust.service.ShelterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/shelters")
@Tag(name = "Shelters")
@SecurityRequirement(name = "bearerAuth")
public class ShelterController {
    private final ShelterService shelters;
    private final ShelterInventoryService inventory;

    public ShelterController(ShelterService shelters, ShelterInventoryService inventory) {
        this.shelters = shelters;
        this.inventory = inventory;
    }

    @GetMapping
    @Operation(summary = "List eligible shelter availability", description = "Requires OUTREACH_WORKER.")
    public List<ShelterAvailabilityResponse> availability() {
        return inventory.listEligibleAvailability();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register your shelter", description = "Requires COORDINATOR. One shelter per coordinator.")
    public ShelterResponse register(@AuthenticationPrincipal Jwt principal, @Valid @RequestBody ShelterRequest request) {
        return shelters.registerShelter(Actor.id(principal), request);
    }

    @GetMapping("/me")
    @Operation(summary = "Read your assigned shelter", description = "Requires COORDINATOR.")
    public ShelterResponse mine(@AuthenticationPrincipal Jwt principal) {
        return shelters.getMine(Actor.id(principal));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Read the specified shelter", description = "Requires its assigned COORDINATOR.")
    public ShelterResponse get(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id) {
        return shelters.getForCoordinator(id, Actor.id(principal));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update the specified shelter", description = "Requires its assigned COORDINATOR.")
    public ShelterResponse update(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id,
                                  @Valid @RequestBody ShelterRequest request) {
        return shelters.updateShelter(id, Actor.id(principal), request);
    }
}
