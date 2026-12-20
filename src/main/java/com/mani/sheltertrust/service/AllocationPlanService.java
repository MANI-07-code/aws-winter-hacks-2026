package com.mani.sheltertrust.service;

import com.mani.sheltertrust.allocation.AllocationEngine;
import com.mani.sheltertrust.notification.NotificationService;
import com.mani.sheltertrust.allocation.AllocationEngine.Result;
import com.mani.sheltertrust.allocation.AllocationEngine.ShelterSnapshot;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse.ProposedTransfer;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse.ShelterAllocation;
import com.mani.sheltertrust.entities.Allocation;
import com.mani.sheltertrust.entities.AllocationPlan;
import com.mani.sheltertrust.entities.AssistanceRequest;
import com.mani.sheltertrust.entities.ResourceTransfer;
import com.mani.sheltertrust.entities.ShelterInventory;
import com.mani.sheltertrust.location.DistanceSource;
import com.mani.sheltertrust.location.GeoPoint;
import com.mani.sheltertrust.location.LocationFailure;
import com.mani.sheltertrust.location.RoutingLocation;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.UnauthorizedOperationException;
import com.mani.sheltertrust.repositories.AllocationPlanRepository;
import com.mani.sheltertrust.repositories.AllocationRepository;
import com.mani.sheltertrust.repositories.AssistanceRequestRepository;
import com.mani.sheltertrust.repositories.ResourceTransferRepository;
import com.mani.sheltertrust.repositories.ShelterInventoryRepository;
import com.mani.sheltertrust.repositories.ShelterInventoryRepository.PlanningStock;
import com.mani.sheltertrust.repositories.ShelterRepository;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.TreeSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Validated
public class AllocationPlanService {
    private static final EnumSet<PlanStatus> ACTIVE_STATUSES =
            EnumSet.of(PlanStatus.PROPOSED, PlanStatus.APPROVED, PlanStatus.CONFIRMED);

    private final AssistanceRequestRepository requests;
    private final AllocationPlanRepository plans;
    private final AllocationRepository allocations;
    private final ResourceTransferRepository transfers;
    private final ShelterInventoryRepository inventory;
    private final ShelterRepository shelters;
    private final AllocationEngine engine;
    private final PlanWorkflow workflow;
    private final NotificationService notifications;
    private final ShelterService shelterLocks;
    private final TransactionTemplate reads;
    private final TransactionTemplate writes;

    public AllocationPlanService(AssistanceRequestRepository requests, AllocationPlanRepository plans,
                                 AllocationRepository allocations, ResourceTransferRepository transfers,
                                 ShelterInventoryRepository inventory, ShelterRepository shelters,
                                 AllocationEngine engine, PlanWorkflow workflow, ShelterService shelterLocks,
                                 PlatformTransactionManager transactions, NotificationService notifications) {
        this.requests = requests;
        this.plans = plans;
        this.allocations = allocations;
        this.transfers = transfers;
        this.inventory = inventory;
        this.shelters = shelters;
        this.engine = engine;
        this.workflow = workflow;
        this.notifications = notifications;
        this.shelterLocks = shelterLocks;
        this.reads = new TransactionTemplate(transactions);
        this.reads.setReadOnly(true);
        this.writes = new TransactionTemplate(transactions);
    }

    public AllocationPlanResponse generatePlan(@NotNull UUID requestId, @NotNull UUID workerId) {
        if (engine.distanceSource() == DistanceSource.SIMULATED) {
            return writes.execute(status -> generateLocked(requestId, workerId, null, null));
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new InvalidBusinessOperationException("Run AWS-backed planning outside an existing transaction");
        }
        PlanningInput input = reads.execute(status -> {
            AssistanceRequest request = requests.findById(requestId)
                    .orElseThrow(() -> new ResourceNotFoundException("Assistance request not found"));
            requireOwner(requestId, workerId);
            plans.findActiveId(requestId, ACTIVE_STATUSES).flatMap(plans::findById)
                    .ifPresent(AllocationPlanService::requireReplaceable);
            return input(request, inventory.findPlanningStock());
        });
        if (input.origin().point() == null) {
            throw new LocationFailure(LocationFailure.Kind.COORDINATES_REQUIRED,
                    "Verify and supply coordinates for the assistance request");
        }

        // No database transaction is active during the AWS calls or the graph calculation.
        Result result = calculate(input);
        return writes.execute(status -> generateLocked(requestId, workerId, input, result));
    }

    private AllocationPlanResponse generateLocked(UUID requestId, UUID workerId, PlanningInput prepared, Result routed) {
        AssistanceRequest request = workflow.lockRequest(requestId);
        requireOwner(requestId, workerId);

        AllocationPlan existing = plans.findActiveId(requestId, ACTIVE_STATUSES)
                .map(planId -> workflow.lockPlan(planId, requestId)).orElse(null);
        if (existing != null) {
            requireReplaceable(existing);
        }

        if (routed != null) {
            participating(routed).forEach(shelterLocks::lockShelter);
        }
        List<PlanningStock> stock = inventory.findPlanningStock();
        PlanningInput current = input(request, stock);
        if (prepared != null && !prepared.equals(current)) {
            throw new LocationFailure(LocationFailure.Kind.LOCATION_STALE,
                    "Locations, demand or shelter availability changed. Generate a new proposal.");
        }
        Result result = routed == null ? calculate(current) : routed;

        long projected = result.allocations().stream().mapToLong(AllocationEngine.Placement::people).sum();
        long placedWheelchair = result.allocations().stream().mapToLong(AllocationEngine.Placement::wheelchairUsers).sum();
        if (result.baselinePeople() > projected || projected > request.getTotalPeople()
                || placedWheelchair > request.getWheelchairUsers()) {
            throw new InvalidBusinessOperationException("Plan exceeds the request demand or falls below its baseline");
        }

        if (existing != null) {
            existing.setStatus(PlanStatus.SUPERSEDED);
            plans.flush();
        }

        AllocationPlan plan = new AllocationPlan(request, result.baselinePeople());
        plan.setDistanceSource(engine.distanceSource());
        var participants = participating(result);
        Map<String, String> routingInputs = new HashMap<>();
        routingInputs.put("request", current.origin().snapshot());
        current.shelters().stream().filter(shelter -> participants.contains(shelter.id()))
                .forEach(shelter -> routingInputs.put(shelter.id().toString(), shelter.routingLocation().snapshot()));
        plan.setRoutingInputs(routingInputs);
        try {
            plans.saveAndFlush(plan);
            WorkflowLockOrder.inserted(WorkflowLockOrder.Row.PLAN, plan.getId());
        } catch (DataIntegrityViolationException failure) {
            throw DuplicateResourceException.translate(failure, "An active plan already exists for this request",
                    "uq_allocation_plan_active_request");
        }

        List<Allocation> proposedAllocations = allocations.saveAll(result.allocations().stream()
                .map(placement -> new Allocation(null, plan, shelters.getReferenceById(placement.shelterId()),
                        placement.people(), placement.wheelchairUsers(),
                        plan.getDistanceSource() == DistanceSource.SIMULATED ? placement.distanceKm() : null, null, 0))
                .toList());
        List<ResourceTransfer> proposedTransfers = transfers.saveAll(result.transfers().stream().map(route -> {
            ResourceTransfer transfer = new ResourceTransfer();
            transfer.setPlan(plan);
            transfer.setDonor(shelters.getReferenceById(route.donorId()));
            transfer.setRecipient(shelters.getReferenceById(route.recipientId()));
            transfer.setBlankets(route.blankets());
            return transfer;
        }).toList());
        notifications.planGenerated(plan.getId(), proposedAllocations, proposedTransfers);
        return response(request, plan, (int) projected, (int) placedWheelchair, stock, result.allocations(),
                proposedTransfers);
    }

    private void requireOwner(UUID requestId, UUID workerId) {
        if (requests.findCurrentOwnerRole(requestId, workerId).orElse(null) != Role.OUTREACH_WORKER) {
            throw new UnauthorizedOperationException("Only the outreach worker who submitted the request can plan it");
        }
    }

    private static void requireReplaceable(AllocationPlan plan) {
        if (plan.isCapacityProtected() || plan.getStatus() != PlanStatus.PROPOSED) {
            throw new InvalidBusinessOperationException("A protected, approved or confirmed plan cannot be replaced");
        }
    }

    private static TreeSet<UUID> participating(Result result) {
        TreeSet<UUID> ids = new TreeSet<>();
        result.allocations().forEach(allocation -> ids.add(allocation.shelterId()));
        result.transfers().forEach(transfer -> {
            ids.add(transfer.donorId());
            ids.add(transfer.recipientId());
        });
        return ids;
    }

    private static PlanningInput input(AssistanceRequest request, List<PlanningStock> stock) {
        var origin = new RoutingLocation(request.getLocation(), request.getLatitude(), request.getLongitude());
        return new PlanningInput(origin, request.getTotalPeople(), request.getWheelchairUsers(),
                stock.stream()
                        .map(AllocationPlanService::snapshot)
                        .filter(snapshot -> (snapshot.hasWater() && snapshot.hasToilets())
                                || snapshot.transferableBlankets() > 0)
                        .sorted(Comparator.comparing(ShelterSnapshot::id)).toList());
    }

    private Result calculate(PlanningInput input) {
        return engine.calculate(input.origin(), input.totalPeople(), input.wheelchairUsers(), input.shelters());
    }

    private record PlanningInput(RoutingLocation origin, int totalPeople, int wheelchairUsers,
                                 List<ShelterSnapshot> shelters) {}

    private static ShelterSnapshot snapshot(PlanningStock stock) {
        // Use the existing inventory arithmetic on the detached scalar snapshot.
        ShelterInventory values = ShelterInventoryService.stockCounts(stock);
        return new ShelterSnapshot(stock.getShelterId(), stock.getLocation(), stock.getHasWater(),
                stock.getHasToilets(), stock.getWheelchairAccessible(), values.getAvailableBeds(),
                values.getAvailableBlankets(), values.getUsableCapacity(), values.getTransferableBlankets(),
                GeoPoint.ofNullable(stock.getLatitude(), stock.getLongitude()));
    }

    private static AllocationPlanResponse response(AssistanceRequest request, AllocationPlan plan,
                                                    int projected, int placedWheelchair, List<PlanningStock> stock,
                                                    List<AllocationEngine.Placement> allocations, List<ResourceTransfer> transfers) {
        Map<UUID, String> names = stock.stream()
                .collect(Collectors.toMap(PlanningStock::getShelterId, PlanningStock::getShelterName));
        List<ShelterAllocation> allocationDetails = allocations.stream().map(allocation -> {
            UUID shelter = allocation.shelterId();
            return new ShelterAllocation(shelter, names.get(shelter), allocation.people(),
                    allocation.wheelchairUsers(), allocation.distanceKm());
        }).toList();
        List<ProposedTransfer> transferDetails = transfers.stream().map(transfer -> {
            UUID donor = transfer.getDonor().getId();
            UUID recipient = transfer.getRecipient().getId();
            return new ProposedTransfer(donor, names.get(donor), recipient, names.get(recipient),
                    transfer.getBlankets(), transfer.getStatus());
        }).toList();

        int demand = plan.getProposalTotalPeople();
        BigDecimal coverage = BigDecimal.valueOf(projected * 100L)
                .divide(BigDecimal.valueOf(demand), 2, RoundingMode.HALF_UP);
        return new AllocationPlanResponse(request.getId(), plan.getId(), plan.getStatus(), demand,
                plan.getBaselinePeople(), projected, projected - plan.getBaselinePeople(), demand - projected,
                plan.getProposalWheelchairUsers() - placedWheelchair, coverage, allocationDetails, transferDetails,
                plan.getDistanceSource());
    }
}
