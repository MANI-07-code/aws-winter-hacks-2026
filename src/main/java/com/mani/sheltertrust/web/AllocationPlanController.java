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

import com.mani.sheltertrust.allocation.DistanceProvider;
import com.mani.sheltertrust.location.DistanceSource;
import com.mani.sheltertrust.location.LocationFailure;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@Tag(name = "Allocation plans", description = "Requires the OUTREACH_WORKER who owns the request.")
@SecurityRequirement(name = "bearerAuth")
public class AllocationPlanController {
    private final AllocationPlanService plans;
    private final PlanQueryService queries;

    private final DistanceProvider distances;

    public AllocationPlanController(AllocationPlanService plans, PlanQueryService queries, DistanceProvider distances) {
        this.plans = plans;
        this.queries = queries;
        this.distances = distances;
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

    @GetMapping("/api/allocation-plans/{planId}/shelters/{shelterId}/road-distance")
    public ResponseEntity<RoadDistance> roadDistance(@AuthenticationPrincipal Jwt principal,
                                                     @PathVariable UUID planId, @PathVariable UUID shelterId) {
        var leg = queries.roadLeg(planId, shelterId, Actor.id(principal));
        if (distances.source() != DistanceSource.AWS_ROAD) {
            throw new LocationFailure(LocationFailure.Kind.LOCATION_DISABLED, "Road routing is unavailable");
        }
        // Resolve coordinates in the read transaction, then call AWS outside it.
        var distance = distances.distances(Set.of(leg)).get(leg);
        if (distance == null) {
            throw new LocationFailure(LocationFailure.Kind.ROUTE_UNREACHABLE, "No road route was returned");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new RoadDistance(distance));
    }

    public record RoadDistance(BigDecimal distanceKm) {}

    @GetMapping("/api/allocation-plans/{planId}")
    public AllocationPlanDetails get(@AuthenticationPrincipal Jwt principal, @PathVariable UUID planId) {
        return queries.getOwn(planId, Actor.id(principal));
    }
}
