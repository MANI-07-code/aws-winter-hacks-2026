package com.mani.sheltertrust.web;

import com.mani.sheltertrust.dto.response.AllocationPlanDetails;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse;
import com.mani.sheltertrust.service.AllocationPlanService;
import com.mani.sheltertrust.service.PlanQueryService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@Tag(name = "Allocation plans", description = "Requires the OUTREACH_WORKER who owns the request.")
@SecurityRequirement(name = "bearerAuth")
public class AllocationPlanController {
    private final AllocationPlanService plans;
    private final PlanQueryService queries;

    public AllocationPlanController(AllocationPlanService plans, PlanQueryService queries) {
        this.plans = plans;
        this.queries = queries;
    }

    @PostMapping("/api/assistance-requests/{requestId}/plans")
    public ResponseEntity<AllocationPlanResponse> generate(@AuthenticationPrincipal Jwt principal, @PathVariable UUID requestId) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(plans.generatePlan(requestId, Actor.id(principal)));
    }

    @GetMapping("/api/assistance-requests/{requestId}/plans")
    public List<AllocationPlanDetails> list(@AuthenticationPrincipal Jwt principal, @PathVariable UUID requestId) {
        return queries.listOwn(requestId, Actor.id(principal));
    }

    @GetMapping("/api/allocation-plans/{planId}")
    public AllocationPlanDetails get(@AuthenticationPrincipal Jwt principal, @PathVariable UUID planId) {
        return queries.getOwn(planId, Actor.id(principal));
    }
}
