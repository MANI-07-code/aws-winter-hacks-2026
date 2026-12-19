package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.response.AllocationPlanDetails;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse.ProposedTransfer;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse.ShelterAllocation;
import com.mani.sheltertrust.dto.response.PlanWorkflowResponse.AllocationCommitment;
import com.mani.sheltertrust.entities.AllocationPlan;
import com.mani.sheltertrust.allocation.DistanceProvider.Leg;
import com.mani.sheltertrust.location.RoutingLocation;
import com.mani.sheltertrust.location.LocationFailure;
import com.mani.sheltertrust.location.DistanceSource;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.repositories.AllocationPlanRepository;
import com.mani.sheltertrust.repositories.AssistanceRequestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PlanQueryService {
    private final AllocationPlanRepository plans;
    private final AssistanceRequestRepository requests;
    private final PlanWorkflow workflow;

    public PlanQueryService(AllocationPlanRepository plans, AssistanceRequestRepository requests, PlanWorkflow workflow) {
        this.plans = plans;
        this.requests = requests;
        this.workflow = workflow;
    }

    public List<AllocationPlanDetails> listOwn(UUID requestId, UUID workerId) {
        if (requests.findCurrentOwnerRole(requestId, workerId).orElse(null) != Role.OUTREACH_WORKER) {
            throw new ResourceNotFoundException("Assistance request not found");
        }
        return plans.findAllByRequestIdOrderByCreatedAtDescIdAsc(requestId).stream().map(this::describe).toList();
    }

    private AllocationPlan ownPlan(UUID planId, UUID workerId) {
        AllocationPlan plan = plans.findByIdAndRequestWorkerId(planId, workerId)
                .orElseThrow(() -> new ResourceNotFoundException("Allocation plan not found"));
        if (requests.findCurrentOwnerRole(plan.getRequest().getId(), workerId).orElse(null) != Role.OUTREACH_WORKER) {
            throw new ResourceNotFoundException("Allocation plan not found");
        }
        return plan;
    }

    public AllocationPlanDetails getOwn(UUID planId, UUID workerId) {
        return describe(ownPlan(planId, workerId));
    }

    public Leg roadLeg(UUID planId, UUID shelterId, UUID workerId) {
        var work = workflow.read(ownPlan(planId, workerId));
        if (work.plan().getDistanceSource() != DistanceSource.AWS_ROAD) {
            throw new LocationFailure(LocationFailure.Kind.LOCATION_DISABLED, "This plan uses simulated distances");
        }
        var shelter = work.allocations().stream().map(row -> row.getShelter())
                .filter(candidate -> candidate.getId().equals(shelterId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Shelter allocation not found"));
        var request = work.request();
        return new Leg(new RoutingLocation(request.getLocation(), request.getLatitude(), request.getLongitude()),
                new RoutingLocation(shelter.getLocation(), shelter.getLatitude(), shelter.getLongitude()));
    }

    private AllocationPlanDetails describe(AllocationPlan plan) {
        var work = workflow.read(plan);
        var progress = work.response();
        var currentDemand = work.request();
        int proposalDemand = plan.getProposalTotalPeople();
        int projected = progress.allocations().stream().mapToInt(AllocationCommitment::people).sum();
        int wheelchair = progress.allocations().stream().mapToInt(AllocationCommitment::wheelchairUsers).sum();
        BigDecimal coverage = BigDecimal.valueOf(projected * 100L)
                .divide(BigDecimal.valueOf(proposalDemand), 2, RoundingMode.HALF_UP);
        var allocations = work.allocations().stream().map(row -> new ShelterAllocation(row.getShelter().getId(),
                row.getShelter().getName(), row.getPeople(), row.getWheelchairUsers(), row.getDistanceKm())).toList();
        var transfers = work.transfers().stream().map(row -> new ProposedTransfer(row.getDonor().getId(),
                row.getDonor().getName(), row.getRecipient().getId(), row.getRecipient().getName(), row.getBlankets(),
                row.getStatus())).toList();
        var projection = new AllocationPlanResponse(currentDemand.getId(), plan.getId(), plan.getStatus(), proposalDemand,
                plan.getBaselinePeople(), projected, projected - plan.getBaselinePeople(),
                proposalDemand - projected, plan.getProposalWheelchairUsers() - wheelchair,
                coverage, allocations, transfers, plan.getDistanceSource());
        return new AllocationPlanDetails(projection, progress,
                progress.allocations().stream().mapToInt(AllocationCommitment::reservedBeds).sum(),
                progress.allocations().stream().mapToInt(AllocationCommitment::pendingBeds).sum(),
                currentDemand.getTotalPeople(), currentDemand.getWheelchairUsers(), plan.isProposalDemandEstimated(),
                work.routingMatches(), work.allocations().stream().collect(java.util.stream.Collectors.toMap(
                        row -> row.getShelter().getId(), row -> new AllocationPlanDetails.ShelterCoordinates(
                                row.getShelter().getLatitude(), row.getShelter().getLongitude()))));
    }
}
