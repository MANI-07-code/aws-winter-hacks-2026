package com.mani.sheltertrust.service;

import com.mani.sheltertrust.allocation.AllocationEngine;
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
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.exception.UnauthorizedOperationException;
import com.mani.sheltertrust.repositories.AllocationPlanRepository;
import com.mani.sheltertrust.repositories.AllocationRepository;
import com.mani.sheltertrust.repositories.AssistanceRequestRepository;
import com.mani.sheltertrust.repositories.ResourceTransferRepository;
import com.mani.sheltertrust.repositories.ShelterInventoryRepository;
import com.mani.sheltertrust.repositories.ShelterInventoryRepository.PlanningStock;
import com.mani.sheltertrust.repositories.ShelterRepository;
import jakarta.persistence.EntityManager;
import jakarta.validation.constraints.NotNull;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumSet;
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
    private final EntityManager entityManager;

    public AllocationPlanService(AssistanceRequestRepository requests, AllocationPlanRepository plans,
                                 AllocationRepository allocations, ResourceTransferRepository transfers,
                                 ShelterInventoryRepository inventory, ShelterRepository shelters,
                                 AllocationEngine engine, EntityManager entityManager) {
        this.requests = requests;
        this.plans = plans;
        this.allocations = allocations;
        this.transfers = transfers;
        this.inventory = inventory;
        this.shelters = shelters;
        this.engine = engine;
        this.entityManager = entityManager;
    }

    @Transactional
    public AllocationPlanResponse generatePlan(@NotNull UUID requestId, @NotNull UUID workerId) {
        AssistanceRequest request = requests.findByIdForPlanning(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Assistance request not found: " + requestId));
        entityManager.refresh(request);
        if (requests.findCurrentOwnerRole(requestId, workerId).orElse(null) != Role.OUTREACH_WORKER) {
            throw new UnauthorizedOperationException("Only the outreach worker who submitted the request can plan it");
        }

        AllocationPlan existing = plans.findActiveForUpdate(requestId, ACTIVE_STATUSES).orElse(null);
        if (existing != null) {
            entityManager.refresh(existing);
            if (existing.getStatus() != PlanStatus.PROPOSED) {
                throw new InvalidBusinessOperationException("An approved or confirmed plan cannot be replaced");
            }
        }

        List<PlanningStock> stock = inventory.findPlanningStock();
        Result result = engine.calculate(request.getLocation(), request.getTotalPeople(), request.getWheelchairUsers(),
                stock.stream().map(AllocationPlanService::snapshot).toList());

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

        AllocationPlan plan = new AllocationPlan();
        plan.setRequest(request);
        plan.setBaselinePeople(result.baselinePeople());
        try {
            plans.saveAndFlush(plan);
        } catch (DataIntegrityViolationException failure) {
            throw DuplicateResourceException.translate(failure, "An active plan already exists for this request",
                    "uq_allocation_plan_active_request");
        }

        List<Allocation> proposedAllocations = allocations.saveAll(result.allocations().stream()
                .map(placement -> new Allocation(null, plan, shelters.getReferenceById(placement.shelterId()),
                        placement.people(), placement.wheelchairUsers(), placement.distanceKm(), null))
                .toList());
        List<ResourceTransfer> proposedTransfers = transfers.saveAll(result.transfers().stream().map(route -> {
            ResourceTransfer transfer = new ResourceTransfer();
            transfer.setPlan(plan);
            transfer.setDonor(shelters.getReferenceById(route.donorId()));
            transfer.setRecipient(shelters.getReferenceById(route.recipientId()));
            transfer.setBlankets(route.blankets());
            return transfer;
        }).toList());
        return response(request, plan, (int) projected, (int) placedWheelchair, stock, proposedAllocations,
                proposedTransfers);
    }

    private static ShelterSnapshot snapshot(PlanningStock stock) {
        // Use the existing inventory arithmetic on the detached scalar snapshot.
        ShelterInventory values = new ShelterInventory(stock.getShelterId(), null, stock.getBeds(),
                stock.getBlankets(), stock.getReservedBeds(), stock.getOutgoingHeld(), null);
        return new ShelterSnapshot(stock.getShelterId(), stock.getLocation(), stock.getHasWater(),
                stock.getHasToilets(), stock.getWheelchairAccessible(), values.getAvailableBeds(),
                values.getAvailableBlankets(), values.getUsableCapacity(), values.getTransferableBlankets());
    }

    private static AllocationPlanResponse response(AssistanceRequest request, AllocationPlan plan,
                                                    int projected, int placedWheelchair, List<PlanningStock> stock,
                                                    List<Allocation> allocations, List<ResourceTransfer> transfers) {
        Map<UUID, String> names = stock.stream()
                .collect(Collectors.toMap(PlanningStock::getShelterId, PlanningStock::getShelterName));
        List<ShelterAllocation> allocationDetails = allocations.stream().map(allocation -> {
            UUID shelter = allocation.getShelter().getId();
            return new ShelterAllocation(shelter, names.get(shelter), allocation.getPeople(),
                    allocation.getWheelchairUsers(), allocation.getDistanceKm());
        }).toList();
        List<ProposedTransfer> transferDetails = transfers.stream().map(transfer -> {
            UUID donor = transfer.getDonor().getId();
            UUID recipient = transfer.getRecipient().getId();
            return new ProposedTransfer(donor, names.get(donor), recipient, names.get(recipient),
                    transfer.getBlankets(), transfer.getStatus());
        }).toList();

        int demand = request.getTotalPeople();
        BigDecimal coverage = BigDecimal.valueOf(projected * 100L)
                .divide(BigDecimal.valueOf(demand), 2, RoundingMode.HALF_UP);
        return new AllocationPlanResponse(request.getId(), plan.getId(), plan.getStatus(), demand,
                plan.getBaselinePeople(), projected, projected - plan.getBaselinePeople(), demand - projected,
                request.getWheelchairUsers() - placedWheelchair, coverage, allocationDetails, transferDetails);
    }
}
