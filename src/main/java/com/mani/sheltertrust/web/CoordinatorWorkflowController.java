package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.response.CoordinatorViews.AllocationItem;
import com.mani.sheltertrust.dto.response.CoordinatorViews.TransferItem;
import com.mani.sheltertrust.service.CoordinatorWorkflowService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@Tag(name = "Coordinator workflow", description = "Requires COORDINATOR with ownership of the relevant shelter.")
@SecurityRequirement(name = "bearerAuth")
public class CoordinatorWorkflowController {
    public record OutgoingAcceptance(@NotNull Boolean transportationAvailable) {
    }

    private final CoordinatorWorkflowService service;

    public CoordinatorWorkflowController(CoordinatorWorkflowService service) {
        this.service = service;
    }

    @GetMapping("/api/coordinator/allocations")
    public List<AllocationItem> allocations(@AuthenticationPrincipal Jwt principal) {
        return service.allocations(Actor.id(principal));
    }

    @GetMapping("/api/coordinator/transfers")
    public List<TransferItem> transfers(@AuthenticationPrincipal Jwt principal) {
        return service.transfers(Actor.id(principal));
    }

    @PostMapping("/api/allocations/{allocationId}/accept")
    public AllocationItem acceptAllocation(@AuthenticationPrincipal Jwt principal, @PathVariable UUID allocationId) {
        return service.acceptAllocation(allocationId, Actor.id(principal));
    }

    @PostMapping("/api/resource-transfers/{transferId}/accept-incoming")
    public TransferItem acceptIncoming(@AuthenticationPrincipal Jwt principal, @PathVariable UUID transferId) {
        return service.acceptIncoming(transferId, Actor.id(principal));
    }

    @PostMapping("/api/resource-transfers/{transferId}/accept-outgoing")
    @Operation(description = "Donor must explicitly confirm transportation is available.")
    public TransferItem acceptOutgoing(@AuthenticationPrincipal Jwt principal, @PathVariable UUID transferId,
                                       @Valid @RequestBody OutgoingAcceptance request) {
        return service.acceptOutgoing(transferId, Actor.id(principal), request.transportationAvailable());
    }

    @PostMapping("/api/resource-transfers/{transferId}/dispatch")
    public TransferItem dispatch(@AuthenticationPrincipal Jwt principal, @PathVariable UUID transferId) {
        return service.dispatch(transferId, Actor.id(principal));
    }

    @PostMapping("/api/resource-transfers/{transferId}/deliver")
    public TransferItem deliver(@AuthenticationPrincipal Jwt principal, @PathVariable UUID transferId) {
        return service.deliver(transferId, Actor.id(principal));
    }
}
