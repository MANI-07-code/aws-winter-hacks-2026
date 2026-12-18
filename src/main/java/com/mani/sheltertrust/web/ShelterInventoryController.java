package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.request.ShelterInventoryRequest;
import com.mani.sheltertrust.dto.response.ShelterInventoryResponse;
import com.mani.sheltertrust.service.ShelterInventoryService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/shelters/{shelterId}/inventory")
@Tag(name = "Inventory", description = "Requires the assigned COORDINATOR. Only bed and blanket totals can be edited.")
@SecurityRequirement(name = "bearerAuth")
public class ShelterInventoryController {
    private final ShelterInventoryService inventory;

    public ShelterInventoryController(ShelterInventoryService inventory) {
        this.inventory = inventory;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ShelterInventoryResponse create(@AuthenticationPrincipal Jwt principal, @PathVariable UUID shelterId,
                                           @Valid @RequestBody ShelterInventoryRequest request) {
        return inventory.createInventory(shelterId, Actor.id(principal), request);
    }

    @GetMapping
    public ShelterInventoryResponse get(@AuthenticationPrincipal Jwt principal, @PathVariable UUID shelterId) {
        return inventory.getForCoordinator(shelterId, Actor.id(principal));
    }

    @PutMapping
    public ShelterInventoryResponse update(@AuthenticationPrincipal Jwt principal, @PathVariable UUID shelterId,
                                           @Valid @RequestBody ShelterInventoryRequest request) {
        return inventory.updateInventory(shelterId, Actor.id(principal), request);
    }
}
