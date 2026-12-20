package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.dto.request.CreateAssistanceRequest;
import com.mani.sheltertrust.dto.request.ShelterInventoryRequest;
import com.mani.sheltertrust.dto.request.ShelterRequest;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse;
import com.mani.sheltertrust.dto.response.PlanWorkflowResponse;
import com.mani.sheltertrust.dto.response.PlanWorkflowResponse.AllocationCommitment;
import com.mani.sheltertrust.dto.response.PlanWorkflowResponse.TransferProgress;
import com.mani.sheltertrust.dto.response.ShelterInventoryResponse;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.entities.AssistanceRequest;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.enums.TransferStatus;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.UnauthorizedOperationException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(AllocationPlanServiceTests.DemonstrationDistances.class)
@Transactional
class AccommodationWorkflowTests {
    @Autowired private AppUsersService users;
    @Autowired private ShelterService shelters;
    @Autowired private ShelterInventoryService inventory;
    @Autowired private AssistanceRequestService requests;
    @Autowired private AllocationPlanService plans;
    @Autowired private AllocationApprovalService approvals;
    @Autowired private ResourceTransferService execution;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;

    @Test
    void originalDemonstrationCompletesEveryApprovalAndTransferStage() {
        Site a = site("Shelter A", 15, 5, false, true);
        Site b = site("Shelter B", 10, 30, true, true);
        Site c = site("Shelter C", 12, 12, true, false);
        Proposal proposal = propose(25, 5, 2);
        PlanWorkflowResponse initial = view(proposal);
        assertThat(proposal.response.baselinePeople()).isEqualTo(15);
        assertThat(proposal.response.projectedAccommodatedPeople()).isEqualTo(25);
        assertThat(initial.allocations()).extracting(AllocationCommitment::shelterId, AllocationCommitment::people,
                AllocationCommitment::wheelchairUsers).containsExactlyInAnyOrder(tuple(a.id, 15, 0), tuple(b.id, 10, 2));
        assertThat(initial.pendingApprovals()).hasSize(4);
        TransferProgress route = initial.transfers().getFirst();
        assertThat(initial.transfers()).hasSize(1);
        assertThat(route.donorId()).isEqualTo(b.id);
        assertThat(route.recipientId()).isEqualTo(a.id);
        assertThat(route.blankets()).isEqualTo(10);
        assertThat(route.status()).isEqualTo(TransferStatus.PROPOSED);

        accept(proposal, a);
        accept(proposal, b);
        approvals.acceptIncomingTransfer(proposal.id(), route.transferId(), a.owner);
        assertThat(view(proposal).status()).isEqualTo(PlanStatus.PROPOSED);
        assertStock(a, 5, 5, 10, 0);
        assertStock(b, 30, 10, 0, 0);
        assertThat(stock(b).protectedSurplus()).isEqualTo(10);
        assertThat(stock(b).transferableBlankets()).isEqualTo(10);
        assertThatThrownBy(() -> plans.generatePlan(proposal.request, proposal.worker))
                .isInstanceOf(InvalidBusinessOperationException.class);

        PlanWorkflowResponse approved = approvals.acceptOutgoingTransfer(proposal.id(), route.transferId(), b.owner, true);
        assertThat(approved.status()).isEqualTo(PlanStatus.APPROVED);
        assertThat(approved.confirmedAt()).isNull();
        assertThat(approved.pendingApprovals()).isEmpty();
        assertThat(approved.transfers().getFirst().status()).isEqualTo(TransferStatus.INITIATED);
        assertThat(approved.transfers().getFirst().transportationConfirmed()).isTrue();
        assertStock(a, 5, 5, 10, 0);
        assertStock(b, 30, 10, 0, 10);

        PlanWorkflowResponse sent = execution.dispatch(proposal.id(), route.transferId(), b.owner);
        assertThat(sent.status()).isEqualTo(PlanStatus.APPROVED);
        assertThat(sent.transfers().getFirst().status()).isEqualTo(TransferStatus.IN_TRANSIT);
        assertStock(a, 5, 5, 10, 0);
        assertStock(b, 20, 10, 0, 0);

        PlanWorkflowResponse delivered = execution.deliver(proposal.id(), route.transferId(), a.owner);
        assertThat(delivered.status()).isEqualTo(PlanStatus.CONFIRMED);
        assertThat(delivered.confirmedAt()).isNotNull();
        assertThat(delivered.transfers().getFirst().status()).isEqualTo(TransferStatus.DELIVERED);
        assertThat(delivered.allocations()).extracting(AllocationCommitment::reservedBeds).containsExactlyInAnyOrder(15, 10);
        assertStock(a, 15, 15, 0, 0);
        assertStock(b, 20, 10, 0, 0);
        assertStock(c, 12, 0, 0, 0);
        assertThat(stock(a).blankets() + stock(b).blankets()).isEqualTo(35);
    }

    @Test
    void transferFirstProtectsBothSheltersUntilFinalAccommodationApproval() {
        Site a = site("Shelter A", 15, 5, false, true);
        Site b = site("Shelter B", 10, 30, true, true);
        Site c = site("Shelter C", 12, 12, true, false);
        Proposal p = propose(25, 5, 2);
        assertThat(p.response.baselinePeople()).isEqualTo(15);
        assertThat(p.response.projectedAccommodatedPeople()).isEqualTo(25);
        assertThat(allocation(p, b).wheelchairUsers()).isEqualTo(2);
        UUID id = view(p).transfers().getFirst().transferId();
        approvals.acceptOutgoingTransfer(p.id(), id, b.owner, true);
        assertThat(view(p).capacityProtected()).isFalse();
        var ready = approvals.acceptIncomingTransfer(p.id(), id, a.owner);
        assertThat(ready.capacityProtected()).isTrue();
        assertThat(ready.transfers().getFirst().status()).isEqualTo(TransferStatus.INITIATED);
        assertThat(approvals.acceptIncomingTransfer(p.id(), id, a.owner)).isEqualTo(ready);
        assertStock(b, 30, 0, 0, 10);
        assertThat(stock(a).availableBeds()).isZero();
        assertThat(stock(a).availableBlankets()).isZero();
        assertThat(allocation(p, a).pendingBeds()).isZero();
        var sent = execution.dispatch(p.id(), id, b.owner);
        assertThat(execution.dispatch(p.id(), id, b.owner)).isEqualTo(sent);
        assertStock(b, 20, 0, 0, 0);
        assertThatThrownBy(() -> plans.generatePlan(p.request, p.worker))
                .isInstanceOf(InvalidBusinessOperationException.class);
        var delivered = execution.deliver(p.id(), id, a.owner);
        assertThat(execution.deliver(p.id(), id, a.owner)).isEqualTo(delivered);
        assertThat(delivered.status()).isEqualTo(PlanStatus.PROPOSED);
        assertThat(delivered.pendingApprovals()).hasSize(2);
        assertThat(stock(a).protectedBlankets()).isEqualTo(15);
        assertStock(a, 15, 0, 0, 0);
        assertThatThrownBy(() -> inventory.updateInventory(a.id, a.owner, new ShelterInventoryRequest(15, 14)))
                .isInstanceOf(InvalidBusinessOperationException.class);
        assertThatThrownBy(() -> shelters.updateShelter(b.id, b.owner,
                new ShelterRequest("Shelter B", "Moved", true, true, true)))
                .isInstanceOf(InvalidBusinessOperationException.class);
        assertThat(propose(25, 5, 2).response.projectedAccommodatedPeople()).isZero();
        accept(p, a);
        assertStock(a, 15, 15, 0, 0);
        assertThat(allocation(p, a).reservedBeds()).isEqualTo(15);
        assertThat(view(p).confirmedAt()).isNull();
        var confirmed = accept(p, b);
        assertThat(confirmed.status()).isEqualTo(PlanStatus.CONFIRMED);
        assertThat(accept(p, b)).isEqualTo(confirmed);
        assertStock(b, 20, 10, 0, 0);
        assertStock(c, 12, 0, 0, 0);
        assertThat(stock(a).blankets() + stock(b).blankets()).isEqualTo(35);
    }

    @Test
    void unrelatedCoordinatorAndOutreachWorkerCannotApproveAnAllocation() {
        Site a = site("Owner", 5, 5, true, true);
        UUID stranger = user(Role.COORDINATOR);
        Proposal proposal = propose(4, 0, 0);
        UUID allocation = allocation(proposal, a).allocationId();

        assertThatThrownBy(() -> approvals.acceptAllocation(proposal.id(), allocation, stranger))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThatThrownBy(() -> approvals.acceptAllocation(proposal.id(), allocation, proposal.worker))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThat(view(proposal).pendingApprovals()).hasSize(1);
        assertStock(a, 5, 0, 0, 0);
    }

    @Test
    void involvedCoordinatorsCanOnlyActForTheirOwnShelters() {
        Site a = site("Recipient", 4, 0, true, true);
        Site b = site("Donor", 0, 4, true, true);
        Proposal proposal = propose(4, 0, 0);
        UUID allocation = allocation(proposal, a).allocationId();
        UUID transfer = view(proposal).transfers().getFirst().transferId();

        assertThatThrownBy(() -> approvals.acceptAllocation(proposal.id(), allocation, b.owner))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThatThrownBy(() -> approvals.acceptIncomingTransfer(proposal.id(), transfer, b.owner))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThatThrownBy(() -> approvals.acceptOutgoingTransfer(proposal.id(), transfer, a.owner, true))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThatThrownBy(() -> approvals.acceptOutgoingTransfer(proposal.id(), transfer, b.owner, false))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("transportation");
        assertThat(view(proposal).pendingApprovals()).hasSize(3);
        approveAll(proposal, List.of(a, b));
        assertThatThrownBy(() -> execution.dispatch(proposal.id(), transfer, a.owner))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThatThrownBy(() -> execution.deliver(proposal.id(), transfer, b.owner))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThatThrownBy(() -> execution.dispatch(proposal.id(), transfer, proposal.worker))
                .isInstanceOf(UnauthorizedOperationException.class);
    }

    @Test
    void duplicateAcceptanceDoesNotReserveTwiceAndNoTransferPlanConfirmsImmediately() {
        Site a = site("One shelter", 10, 10, true, true);
        Proposal proposal = propose(8, 0, 3);

        PlanWorkflowResponse first = accept(proposal, a);
        assertThat(first.status()).isEqualTo(PlanStatus.CONFIRMED);
        assertThat(first.confirmedAt()).isNotNull();
        assertThat(first.transfers()).isEmpty();
        PlanWorkflowResponse stored = view(proposal);
        PlanWorkflowResponse repeated = accept(proposal, a);
        assertThat(repeated).isEqualTo(stored);
        assertStock(a, 10, 8, 0, 0);
    }

    @Test
    void conditionalAcceptanceAndAllTransferOperationsAreIdempotent() {
        Site a = site("Recipient", 3, 0, true, true);
        Site b = site("Donor", 0, 3, true, true);
        Proposal proposal = propose(3, 0, 0);
        UUID route = view(proposal).transfers().getFirst().transferId();

        accept(proposal, a);
        PlanWorkflowResponse conditional = view(proposal);
        assertThat(accept(proposal, a)).isEqualTo(conditional);
        assertThat(conditional.status()).isEqualTo(PlanStatus.PROPOSED);
        assertStock(a, 0, 0, 3, 0);
        approvals.acceptIncomingTransfer(proposal.id(), route, a.owner);
        PlanWorkflowResponse incoming = view(proposal);
        assertThat(approvals.acceptIncomingTransfer(proposal.id(), route, a.owner)).isEqualTo(incoming);
        approvals.acceptOutgoingTransfer(proposal.id(), route, b.owner, true);
        PlanWorkflowResponse held = view(proposal);
        assertThat(approvals.acceptOutgoingTransfer(proposal.id(), route, b.owner, true)).isEqualTo(held);
        assertStock(b, 3, 0, 0, 3);
        execution.dispatch(proposal.id(), route, b.owner);
        PlanWorkflowResponse sent = view(proposal);
        assertThat(execution.dispatch(proposal.id(), route, b.owner)).isEqualTo(sent);
        assertStock(b, 0, 0, 0, 0);
        execution.deliver(proposal.id(), route, a.owner);
        PlanWorkflowResponse complete = view(proposal);
        assertThat(execution.deliver(proposal.id(), route, a.owner)).isEqualTo(complete);
        assertThat(execution.dispatch(proposal.id(), route, b.owner)).isEqualTo(complete);
        assertStock(a, 3, 3, 0, 0);
    }

    @Test
    void rejectsDispatchBeforeApprovalAndDeliveryBeforeDispatch() {
        Site a = site("Recipient", 3, 0, true, true);
        Site b = site("Donor", 0, 3, true, true);
        Proposal proposal = propose(3, 0, 0);
        UUID transfer = view(proposal).transfers().getFirst().transferId();
        assertThatThrownBy(() -> execution.dispatch(proposal.id(), transfer, b.owner))
                .isInstanceOf(InvalidBusinessOperationException.class);
        assertThatThrownBy(() -> execution.deliver(proposal.id(), transfer, a.owner))
                .isInstanceOf(InvalidBusinessOperationException.class);
        approveAll(proposal, List.of(a, b));
        assertThatThrownBy(() -> execution.deliver(proposal.id(), transfer, a.owner))
                .isInstanceOf(InvalidBusinessOperationException.class);
        assertThat(view(proposal).status()).isEqualTo(PlanStatus.APPROVED);
        assertThat(view(proposal).transfers().getFirst().status()).isEqualTo(TransferStatus.INITIATED);
        assertStock(a, 0, 0, 3, 0);
        assertStock(b, 3, 0, 0, 3);
    }

    @Test
    void facilitiesAndAccessibilityAreRevalidatedAtFinalApproval() {
        Site a = site("Accessible", 4, 4, true, true);
        Proposal proposal = propose(4, 0, 1);
        shelters.updateShelter(a.id, a.owner, new ShelterRequest("Accessible", "Accessible", true, false, true));
        assertThatThrownBy(() -> accept(proposal, a)).isInstanceOf(InvalidBusinessOperationException.class)
                .hasMessageContaining("facilities");
        assertStock(a, 4, 0, 0, 0);
    }

    @Test
    void changedAccessibilityPreventsApprovalOfWheelchairPlacement() {
        Site a = site("Accessible", 4, 4, true, true);
        Proposal proposal = propose(4, 0, 1);
        shelters.updateShelter(a.id, a.owner, new ShelterRequest("Accessible", "Accessible", true, true, false));
        assertThatThrownBy(() -> accept(proposal, a)).isInstanceOf(InvalidBusinessOperationException.class)
                .hasMessageContaining("accessibility");
        assertStock(a, 4, 0, 0, 0);
    }

    @Test
    void multipleDonorsAndRecipientsConfirmOnlyAfterTheLastDelivery() {
        Site a = site("Recipient A", 3, 0, true, true);
        Site b = site("Recipient B", 3, 0, true, true);
        Site c = site("Donor C", 0, 3, true, true);
        Site d = site("Donor D", 0, 3, true, true);
        List<Site> sites = List.of(a, b, c, d);
        Proposal proposal = propose(6, 0, 1);
        PlanWorkflowResponse approved = approveAll(proposal, sites);
        assertThat(approved.transfers()).extracting(TransferProgress::donorId).contains(c.id, d.id);
        assertThat(approved.transfers()).extracting(TransferProgress::recipientId).contains(a.id, b.id);

        List<TransferProgress> routes = approved.transfers();
        for (int i = 0; i < routes.size(); i++) {
            TransferProgress transfer = routes.get(i);
            execution.dispatch(proposal.id(), transfer.transferId(), owner(sites, transfer.donorId()));
            PlanWorkflowResponse received = execution.deliver(proposal.id(), transfer.transferId(),
                    owner(sites, transfer.recipientId()));
            if (i < routes.size() - 1) {
                assertThat(received.status()).isEqualTo(PlanStatus.APPROVED);
                assertThat(received.confirmedAt()).isNull();
                assertThat(received.allocations().stream().mapToInt(AllocationCommitment::pendingBeds).sum()).isPositive();
            } else {
                assertThat(received.status()).isEqualTo(PlanStatus.CONFIRMED);
            }
        }
        assertStock(a, 3, 3, 0, 0);
        assertStock(b, 3, 3, 0, 0);
        assertStock(c, 0, 0, 0, 0);
        assertStock(d, 0, 0, 0, 0);
    }

    @Test
    void deliveryConvertsOnlyPendingBedsBelongingToItsPlan() {
        Site a = site("Recipient", 6, 0, true, true);
        Site b = site("Donor", 0, 6, true, true);
        Proposal first = propose(3, 0, 0);
        TransferProgress firstRoute = approveAll(first, List.of(a, b)).transfers().getFirst();
        Proposal second = propose(3, 0, 0);
        TransferProgress secondRoute = approveAll(second, List.of(a, b)).transfers().getFirst();
        assertStock(a, 0, 0, 6, 0);
        assertStock(b, 6, 0, 0, 6);

        execution.dispatch(second.id(), secondRoute.transferId(), b.owner);
        execution.deliver(second.id(), secondRoute.transferId(), a.owner);
        assertStock(a, 3, 3, 3, 0);
        assertThat(view(second).status()).isEqualTo(PlanStatus.CONFIRMED);
        assertThat(view(first).status()).isEqualTo(PlanStatus.APPROVED);
        assertThat(allocation(first, a).pendingBeds()).isEqualTo(3);
        execution.dispatch(first.id(), firstRoute.transferId(), b.owner);
        execution.deliver(first.id(), firstRoute.transferId(), a.owner);
        assertStock(a, 6, 6, 0, 0);
        assertThat(view(first).status()).isEqualTo(PlanStatus.CONFIRMED);
    }

    @Test
    void coordinatorUpdatesProtectPendingBedsHoldsAndCommittedFacilities() {
        Site a = site("Recipient", 6, 2, true, true);
        Site b = site("Donor", 0, 8, true, true);
        Proposal proposal = propose(6, 0, 2);
        approveAll(proposal, List.of(a, b));
        assertStock(a, 2, 2, 4, 0);
        assertStock(b, 8, 0, 0, 4);

        assertThatThrownBy(() -> inventory.updateInventory(a.id, a.owner, new ShelterInventoryRequest(5, 2)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("pending");
        assertThatThrownBy(() -> inventory.updateInventory(a.id, a.owner, new ShelterInventoryRequest(6, 1)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("Blankets");
        assertThatThrownBy(() -> inventory.updateInventory(b.id, b.owner, new ShelterInventoryRequest(0, 3)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("held");
        assertThatThrownBy(() -> inventory.updateInventory(b.id, b.owner, new ShelterInventoryRequest(5, 8)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("surplus");
        assertThatThrownBy(() -> shelters.updateShelter(a.id, a.owner,
                new ShelterRequest("Recipient", "Recipient", true, false, true)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("Facilities");
        assertThatThrownBy(() -> shelters.updateShelter(a.id, a.owner,
                new ShelterRequest("Recipient", "Recipient", true, true, false)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("accessibility");
        assertThatThrownBy(() -> shelters.updateShelter(b.id, b.owner,
                new ShelterRequest("Donor", "Donor", false, true, true)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("Facilities");
        inventory.updateInventory(a.id, a.owner, new ShelterInventoryRequest(7, 3));
        assertStock(a, 3, 2, 4, 0);
    }

    @Test
    void pendingBedsBlockOldProposalsAndAreExcludedFromNewOnes() {
        Site a = site("Recipient", 10, 0, true, true);
        Site b = site("Donor", 0, 20, true, true);
        Proposal first = propose(8, 0, 0);
        Proposal second = propose(8, 0, 0);
        assertThat(second.response.projectedAccommodatedPeople()).isEqualTo(8);
        approveAll(first, List.of(a, b));

        assertThat(stock(a).availableBeds()).isEqualTo(2);
        assertThat(propose(8, 0, 0).response.projectedAccommodatedPeople()).isEqualTo(2);
        assertThatThrownBy(() -> approveAll(second, List.of(a, b)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("beds");
        assertStock(a, 0, 0, 8, 0);
    }

    @Test
    void anApprovedPlanCannotBeRegenerated() {
        Site a = site("Recipient", 3, 0, true, true);
        Site b = site("Donor", 0, 3, true, true);
        Proposal proposal = propose(3, 0, 0);
        approveAll(proposal, List.of(a, b));
        assertThatThrownBy(() -> plans.generatePlan(proposal.request, proposal.worker))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("cannot be replaced");
        assertThat(view(proposal).status()).isEqualTo(PlanStatus.APPROVED);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void competingConcurrentApprovalsCannotDoubleBookBeds() throws Exception {
        Site a = site("Shared beds", 10, 10, true, true);
        Proposal first = propose(8, 0, 0);
        Proposal second = propose(8, 0, 0);
        try {
            assertThat(first.response.projectedAccommodatedPeople()).isEqualTo(8);
            assertThat(second.response.projectedAccommodatedPeople()).isEqualTo(8);
            assertStock(a, 10, 0, 0, 0);

            race(() -> accept(first, a), () -> accept(second, a), "beds");

            assertThat(view(first).status()).isEqualTo(PlanStatus.CONFIRMED);
            assertThat(view(second).status()).isEqualTo(PlanStatus.PROPOSED);
            assertThat(view(second).pendingApprovals()).hasSize(1);
            assertStock(a, 10, 8, 0, 0);
            assertThat(stock(a).availableBeds()).isEqualTo(2);
            assertThat(stock(a).availableBlankets()).isEqualTo(2);
        } finally {
            cleanup(List.of(first, second), List.of(a));
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void competingConcurrentApprovalsCannotDoubleHoldTheSameSurplus() throws Exception {
        Site a = site("Recipient", 16, 0, true, true);
        Site b = site("Shared donor", 0, 10, true, true);
        Proposal first = propose(8, 0, 0);
        Proposal second = propose(8, 0, 0);
        try {
            UUID route1 = signIncoming(first, a);
            UUID route2 = signIncoming(second, a);
            race(() -> approvals.acceptOutgoingTransfer(first.id(), route1, b.owner, true),
                    () -> approvals.acceptOutgoingTransfer(second.id(), route2, b.owner, true), "transferable blankets");

            assertThat(view(first).transfers().getFirst().status()).isEqualTo(TransferStatus.INITIATED);
            assertThat(stock(a).protectedBeds()).isEqualTo(8);
            accept(first, a);
            assertThat(view(first).status()).isEqualTo(PlanStatus.APPROVED);
            assertThat(view(second).status()).isEqualTo(PlanStatus.PROPOSED);
            assertThat(view(second).transfers().getFirst().donorAcceptedAt()).isNull();
            assertStock(a, 0, 0, 8, 0);
            assertStock(b, 10, 0, 0, 8);
        } finally {
            cleanup(List.of(first, second), List.of(a, b));
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failedFirstCommitmentRollsBackAllSheltersAndCanBeRegenerated() {
        Site a = site("First", 4, 4, true, true);
        Site b = site("Second", 4, 4, true, true);
        Proposal proposal = propose(8, 0, 0);
        try {
            Site earlier = a.id.compareTo(b.id) < 0 ? a : b;
            Site later = earlier.equals(a) ? b : a;
            inventory.updateInventory(later.id, later.owner, new ShelterInventoryRequest(3, 4));
            List<Map<String, Object>> before = inventoryRows();

            assertThatThrownBy(() -> accept(proposal, earlier))
                    .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("beds");

            PlanWorkflowResponse rejected = view(proposal);
            assertThat(rejected.status()).isEqualTo(PlanStatus.PROPOSED);
            assertThat(rejected.pendingApprovals()).hasSize(2);
            assertThat(inventoryRows()).isEqualTo(before);
            assertStock(earlier, 4, 0, 0, 0);
            assertStock(later, 4, 0, 0, 0);
            assertThat(plans.generatePlan(proposal.request, proposal.worker).projectedAccommodatedPeople()).isEqualTo(7);
            assertThat(view(proposal).status()).isEqualTo(PlanStatus.SUPERSEDED);
        } finally {
            cleanup(List.of(proposal), List.of(a, b));
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentCoordinatorEditRevalidatesAfterApprovalCommits() throws Exception {
        Site a = site("Shared beds", 10, 10, true, true);
        Proposal proposal = propose(8, 0, 0);
        try {
            race(() -> accept(proposal, a),
                    () -> inventory.updateInventory(a.id, a.owner, new ShelterInventoryRequest(7, 10)), "reservations");
            assertThat(view(proposal).status()).isEqualTo(PlanStatus.CONFIRMED);
            assertThat(stock(a).beds()).isEqualTo(10);
            assertStock(a, 10, 8, 0, 0);
        } finally {
            cleanup(List.of(proposal), List.of(a));
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void aCoordinatorRevokedByAnotherTransactionCannotApproveThroughACachedEntity() {
        Site a = site("Role revoked", 4, 4, true, true);
        Proposal proposal = propose(4, 0, 0);
        UUID allocation = allocation(proposal, a).allocationId();
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            assertThatThrownBy(() -> transaction().executeWithoutResult(status -> {
                AppUsers cached = entityManager.find(AppUsers.class, a.owner);
                assertThat(cached.getRole()).isEqualTo(Role.COORDINATOR);
                Future<Integer> change = executor.submit(() -> transaction().execute(write ->
                        jdbc.update("update app_user set role = 'OUTREACH_WORKER' where id = ?", a.owner)));
                try {
                    assertThat(change.get(10, TimeUnit.SECONDS)).isEqualTo(1);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                } catch (ExecutionException | TimeoutException failure) {
                    throw new AssertionError(failure);
                }
                assertThat(cached.getRole()).isEqualTo(Role.COORDINATOR);
                approvals.acceptAllocation(proposal.id(), allocation, a.owner);
            })).isInstanceOf(UnauthorizedOperationException.class);
            assertThat(view(proposal).pendingApprovals()).hasSize(1);
            assertStock(a, 4, 0, 0, 0);
        } finally {
            cleanup(List.of(proposal), List.of(a));
        }
    }

    @Test
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rejectsShelterRegistrationAfterTheCachedCoordinatorLosesTheRole() {
        UUID owner = user(Role.COORDINATOR);
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            assertThatThrownBy(() -> transaction().executeWithoutResult(status -> {
                AppUsers cached = entityManager.find(AppUsers.class, owner);
                assertThat(cached.getRole()).isEqualTo(Role.COORDINATOR);
                assertThat(await(executor.submit(() -> jdbc.update(
                        "update app_user set role = 'OUTREACH_WORKER' where id = ?", owner)))).isEqualTo(1);
                assertThat(cached.getRole()).isEqualTo(Role.COORDINATOR);
                shelters.registerShelter(owner, new ShelterRequest("Revoked", "Hall", true, true, true));
            })).isInstanceOf(UnauthorizedOperationException.class);
            assertThat(jdbc.queryForObject("select count(*) from shelter where coordinator_id = ?", Integer.class, owner))
                    .isZero();
        } finally {
            transaction().executeWithoutResult(status -> {
                jdbc.update("delete from shelter where coordinator_id = ?", owner);
                jdbc.update("delete from app_user where id = ?", owner);
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"7, 2", "8, 3", "8, 1"})
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void finalApprovalRejectsConcurrentDemandChangesDespiteACachedRequest(int total, int wheelchair) {
        Site a = site("Updated demand", 10, 10, true, true);
        Proposal proposal = propose(8, 0, 2);
        UUID allocation = allocation(proposal, a).allocationId();
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            List<Map<String, Object>> before = inventoryRows();
            assertThatThrownBy(() -> transaction().executeWithoutResult(status -> {
                AssistanceRequest cached = entityManager.find(AssistanceRequest.class, proposal.request);
                assertThat(cached.getTotalPeople()).isEqualTo(8);
                assertThat(cached.getWheelchairUsers()).isEqualTo(2);
                assertThat(await(executor.submit(() -> jdbc.update("""
                        update assistance_request set total_people = ?, wheelchair_users = ? where id = ?
                        """, total, wheelchair, proposal.request)))).isEqualTo(1);
                assertThat(cached.getTotalPeople()).isEqualTo(8);
                assertThat(cached.getWheelchairUsers()).isEqualTo(2);
                approvals.acceptAllocation(proposal.id(), allocation, a.owner);
            })).isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("assistance request");
            assertThat(view(proposal).status()).isEqualTo(PlanStatus.PROPOSED);
            assertThat(view(proposal).pendingApprovals()).hasSize(1);
            assertThat(inventoryRows()).isEqualTo(before);
        } finally {
            cleanup(List.of(proposal), List.of(a));
        }
    }

    @Test
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rejectsInventoryThenApprovalCompositionBeforeItCanDeadlock() {
        Site a = site("Composed lock order", 10, 10, true, true);
        Proposal proposal = propose(8, 0, 0);
        UUID allocation = allocation(proposal, a).allocationId();
        var competing = new AtomicReference<Future<PlanWorkflowResponse>>();
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            assertThatThrownBy(() -> transaction().executeWithoutResult(status -> {
                jdbc.execute("set local lock_timeout = '4s'");
                inventory.updateInventory(a.id, a.owner, new ShelterInventoryRequest(10, 11));
                competing.set(executor.submit(() -> transaction().execute(other -> {
                    jdbc.execute("set local lock_timeout = '8s'");
                    return approvals.acceptAllocation(proposal.id(), allocation, a.owner);
                })));
                assertThat(awaitDatabaseLock()).isTrue();
                approvals.acceptAllocation(proposal.id(), allocation, a.owner);
            })).isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("lock order");
            assertThat(await(competing.get()).status()).isEqualTo(PlanStatus.CONFIRMED);
            assertStock(a, 10, 8, 0, 0);
        } finally {
            cleanup(List.of(proposal), List.of(a));
        }
    }

    @Test
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void independentConcurrentDeliveryRequestsCreditBlanketsOnce() {
        Site a = site("Concurrent receipt", 7, 2, true, true);
        Site b = site("Donor", 0, 9, true, true);
        Proposal proposal = propose(7, 0, 0);
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            UUID route = prepareTransfer(proposal, a);
            approvals.acceptOutgoingTransfer(proposal.id(), route, b.owner, true);
            execution.dispatch(proposal.id(), route, b.owner);

            Future<PlanWorkflowResponse> duplicate = transaction().execute(status -> {
                assertThat(execution.deliver(proposal.id(), route, a.owner).status()).isEqualTo(PlanStatus.CONFIRMED);
                Future<PlanWorkflowResponse> pending = executor.submit(() -> execution.deliver(proposal.id(), route, a.owner));
                assertThat(awaitDatabaseLock()).isTrue();
                assertThat(pending.isDone()).isFalse();
                return pending;
            });

            assertThat(await(duplicate).transfers().getFirst().status()).isEqualTo(TransferStatus.DELIVERED);
            assertStock(a, 7, 7, 0, 0);
            assertStock(b, 4, 0, 0, 0);
        } finally {
            cleanup(List.of(proposal), List.of(a, b));
        }
    }

    @Test
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentPlansCannotBookBedsPendingDelivery() throws Exception {
        Site a = site("Pending rooms", 10, 0, true, true);
        Site b = site("Large surplus", 0, 20, true, true);
        Proposal first = propose(8, 0, 0);
        Proposal second = propose(8, 0, 0);
        List<Proposal> proposals = new ArrayList<>(List.of(first, second));
        try {
            UUID firstRoute = signIncoming(first, a);
            signIncoming(second, a);
            race(() -> accept(first, a), () -> accept(second, a), "beds");
            assertStock(a, 0, 0, 8, 0);
            approvals.acceptOutgoingTransfer(first.id(), firstRoute, b.owner, true);
            assertStock(b, 20, 0, 0, 8);
            assertThat(view(second).status()).isEqualTo(PlanStatus.PROPOSED);

            Proposal fresh = propose(8, 0, 0);
            proposals.add(fresh);
            assertThat(fresh.response.projectedAccommodatedPeople()).isEqualTo(2);
        } finally {
            cleanup(proposals, List.of(a, b));
        }
    }

    @Test
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentFacilityEditCannotInvalidateAnApprovedWheelchairPlacement() throws Exception {
        Site a = site("Editable facilities", 10, 10, true, true);
        Proposal proposal = propose(8, 0, 2);
        try {
            UUID allocation = allocation(proposal, a).allocationId();
            race(() -> approvals.acceptAllocation(proposal.id(), allocation, a.owner),
                    () -> shelters.updateShelter(a.id, a.owner,
                            new ShelterRequest("Editable facilities", "Hall", true, false, true)), "Facilities");
            assertThat(shelters.getShelterById(a.id).hasToilets()).isTrue();
            assertThat(view(proposal).status()).isEqualTo(PlanStatus.CONFIRMED);
            assertStock(a, 10, 8, 0, 0);
        } finally {
            cleanup(List.of(proposal), List.of(a));
        }
    }

    @Test
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void finalApprovalWinningTheRequestLockPreventsRegeneration() throws Exception {
        Site a = site("Recipient", 6, 0, true, true);
        Site b = site("Donor", 0, 9, true, true);
        Proposal proposal = propose(6, 0, 0);
        try {
            UUID route = prepareTransfer(proposal, a);
            race(() -> approvals.acceptOutgoingTransfer(proposal.id(), route, b.owner, true),
                    () -> plans.generatePlan(proposal.request, proposal.worker), "cannot be replaced");
            assertThat(view(proposal).status()).isEqualTo(PlanStatus.APPROVED);
            assertStock(a, 0, 0, 6, 0);
            assertStock(b, 9, 0, 0, 6);
            assertThat(planStatuses(proposal)).containsExactly("APPROVED");
        } finally {
            cleanup(List.of(proposal), List.of(a, b));
        }
    }

    @Test
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void regenerationWinningTheRequestLockPreventsOldApproval() throws Exception {
        Site a = site("Original and replacement", 10, 10, true, true);
        Proposal proposal = propose(8, 0, 0);
        try {
            UUID allocation = allocation(proposal, a).allocationId();
            race(() -> plans.generatePlan(proposal.request, proposal.worker),
                    () -> approvals.acceptAllocation(proposal.id(), allocation, a.owner), "superseded");
            assertThat(view(proposal).status()).isEqualTo(PlanStatus.SUPERSEDED);
            assertThat(planStatuses(proposal)).containsExactlyInAnyOrder("PROPOSED", "SUPERSEDED");
            assertStock(a, 10, 0, 0, 0);
        } finally {
            cleanup(List.of(proposal), List.of(a));
        }
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void deliveryAndAccommodationApprovalSerializeInEitherOrder(boolean deliveryFirst) {
        Site a = site("Recipient", 7, 2, true, true);
        Site b = site("Donor", 0, 9, true, true);
        Proposal plan = propose(7, 0, 0);
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            UUID route = signIncoming(plan, a);
            approvals.acceptOutgoingTransfer(plan.id(), route, b.owner, true);
            execution.dispatch(plan.id(), route, b.owner);
            UUID placement = allocation(plan, a).allocationId();
            Future<PlanWorkflowResponse> waiting = transaction().execute(status -> {
                if (deliveryFirst) {
                    execution.deliver(plan.id(), route, a.owner);
                    assertThat(stock(a).protectedBlankets()).isEqualTo(7);
                    assertStock(a, 7, 0, 0, 0);
                } else {
                    approvals.acceptAllocation(plan.id(), placement, a.owner);
                    assertStock(a, 2, 2, 5, 0);
                }
                var second = executor.submit(() -> deliveryFirst
                        ? approvals.acceptAllocation(plan.id(), placement, a.owner)
                        : execution.deliver(plan.id(), route, a.owner));
                assertThat(awaitDatabaseLock()).isTrue();
                return second;
            });
            assertThat(await(waiting).status()).isEqualTo(PlanStatus.CONFIRMED);
            assertThat(view(plan).confirmedAt()).isNotNull();
            assertStock(a, 7, 7, 0, 0);
            assertStock(b, 4, 0, 0, 0);
            assertThat(stock(a).protectedBlankets()).isZero();
            assertThat(stock(a).protectedBeds()).isZero();
        } finally {
            cleanup(List.of(plan), List.of(a, b));
        }
    }

    @Test
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void firstAccommodationApprovalProtectsDonorSurplusAgainstConcurrentEdit() throws Exception {
        Site a = site("Recipient", 7, 2, true, true);
        Site b = site("Donor", 3, 9, true, true);
        Proposal plan = propose(10, 0, 0);
        try {
            // Nine blankets still cover the three beds. Six would consume protected surplus.
            race(() -> accept(plan, a),
                    () -> inventory.updateInventory(b.id, b.owner, new ShelterInventoryRequest(3, 6)), "held");
            assertThat(view(plan).status()).isEqualTo(PlanStatus.PROPOSED);
            assertStock(a, 2, 2, 5, 0);
            assertStock(b, 9, 0, 0, 0);
            assertThat(stock(b).protectedBeds()).isEqualTo(3);
            assertThat(stock(b).protectedBlankets()).isEqualTo(3);
            assertThat(stock(b).protectedSurplus()).isEqualTo(5);
            assertThat(stock(b).transferableBlankets()).isOne();
            inventory.updateInventory(b.id, b.owner, new ShelterInventoryRequest(3, 8));
            assertThat(stock(b).transferableBlankets()).isZero();
            assertThatThrownBy(() -> inventory.updateInventory(b.id, b.owner, new ShelterInventoryRequest(2, 8)))
                    .isInstanceOf(InvalidBusinessOperationException.class);
            assertThatThrownBy(() -> inventory.updateInventory(a.id, a.owner,
                    new ShelterInventoryRequest(7, Integer.MAX_VALUE - 4)))
                    .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("capacity");
            assertThat(approveAll(plan, List.of(a, b)).status()).isEqualTo(PlanStatus.APPROVED);
            assertStock(b, 8, 3, 0, 5);
            assertThat(stock(b).protectedSurplus()).isZero();
        } finally {
            cleanup(List.of(plan), List.of(a, b));
        }
    }

    @Test
    void legacyConditionalPlacementBecomesCommittedOnceOnEffectiveTransferApproval() {
        Site a = site("Recipient", 7, 2, true, true);
        Site b = site("Donor", 0, 9, true, true);
        Proposal plan = propose(7, 0, 0);
        UUID route = signIncoming(plan, a);
        // V6 persisted conditional acceptances on PROPOSED plans without touching stock.
        entityManager.flush();
        jdbc.update("update allocation set approved_at = now() where plan_id = ?", plan.id());
        entityManager.clear();
        assertThat(view(plan).capacityProtected()).isFalse();
        assertThat(allocation(plan, a).reservedBeds()).isZero();
        assertStock(a, 2, 0, 0, 0);
        var approved = approvals.acceptOutgoingTransfer(plan.id(), route, b.owner, true);
        assertThat(approved.status()).isEqualTo(PlanStatus.APPROVED);
        assertThat(accept(plan, a)).isEqualTo(approved);
        assertStock(a, 2, 2, 5, 0);
        assertStock(b, 9, 0, 0, 5);
        execution.dispatch(plan.id(), route, b.owner);
        assertThat(execution.deliver(plan.id(), route, a.owner).status()).isEqualTo(PlanStatus.CONFIRMED);
        assertStock(a, 7, 7, 0, 0);
    }

    private List<String> planStatuses(Proposal proposal) {
        return jdbc.queryForList("select status from allocation_plan where request_id = ?", String.class, proposal.request);
    }

    private static <T> T await(Future<T> result) {
        try {
            return result.get(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } catch (ExecutionException | TimeoutException failure) {
            throw new AssertionError(failure);
        }
    }

    private void race(Runnable first, Callable<?> second, String rejection) throws Exception {
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<?> waiting = transaction().execute(status -> {
                first.run();
                Future<?> blocked = executor.submit(second);
                assertThat(awaitDatabaseLock()).isTrue();
                assertThat(blocked.isDone()).isFalse();
                return blocked;
            });
            assertThatThrownBy(() -> waiting.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(InvalidBusinessOperationException.class)
                    .satisfies(failure -> assertThat(failure.getCause()).hasMessageContaining(rejection));
        }
    }

    private boolean awaitDatabaseLock() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    select exists (select 1 from pg_locks where locktype = 'transactionid' and not granted
                        and pg_backend_pid() = any(pg_blocking_pids(pid)))
                    """, Boolean.class))) {
                return true;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }
        return false;
    }

    private UUID prepareTransfer(Proposal proposal, Site recipient) {
        accept(proposal, recipient);
        return signIncoming(proposal, recipient);
    }

    private UUID signIncoming(Proposal proposal, Site recipient) {
        UUID transfer = view(proposal).transfers().getFirst().transferId();
        approvals.acceptIncomingTransfer(proposal.id(), transfer, recipient.owner);
        return transfer;
    }

    private PlanWorkflowResponse approveAll(Proposal proposal, List<Site> sites) {
        PlanWorkflowResponse initial = view(proposal);
        for (AllocationCommitment allocation : initial.allocations()) {
            approvals.acceptAllocation(proposal.id(), allocation.allocationId(), owner(sites, allocation.shelterId()));
        }
        for (TransferProgress transfer : initial.transfers()) {
            approvals.acceptIncomingTransfer(proposal.id(), transfer.transferId(), owner(sites, transfer.recipientId()));
            approvals.acceptOutgoingTransfer(proposal.id(), transfer.transferId(), owner(sites, transfer.donorId()), true);
        }
        return view(proposal);
    }

    private static UUID owner(List<Site> sites, UUID shelter) {
        return sites.stream().filter(site -> site.id.equals(shelter)).findFirst().orElseThrow().owner;
    }

    private PlanWorkflowResponse accept(Proposal proposal, Site site) {
        return approvals.acceptAllocation(proposal.id(), allocation(proposal, site).allocationId(), site.owner);
    }

    private AllocationCommitment allocation(Proposal proposal, Site site) {
        return view(proposal).allocations().stream().filter(allocation -> allocation.shelterId().equals(site.id))
                .findFirst().orElseThrow();
    }

    private PlanWorkflowResponse view(Proposal proposal) {
        return approvals.getWorkflow(proposal.id(), proposal.worker);
    }

    private ShelterInventoryResponse stock(Site site) {
        return inventory.getInventory(site.id);
    }

    private void assertStock(Site site, int blankets, int reserved, int pending, int held) {
        ShelterInventoryResponse actual = stock(site);
        assertThat(actual.blankets()).isEqualTo(blankets);
        assertThat(actual.reservedBeds()).isEqualTo(reserved);
        assertThat(actual.pendingBeds()).isEqualTo(pending);
        assertThat(actual.outgoingHeld()).isEqualTo(held);
    }

    private List<Map<String, Object>> inventoryRows() {
        return jdbc.queryForList("select * from shelter_inventory order by shelter_id");
    }

    private UUID user(Role role) {
        return users.createUser(new CreateAppUserRequest("Fixture", UUID.randomUUID() + "@example.test",
                null, null, role)).id();
    }

    private Site site(String name, int beds, int blankets, boolean accessible, boolean toilets) {
        UUID owner = user(Role.COORDINATOR);
        UUID id = shelters.registerShelter(owner, new ShelterRequest(name, name, true, toilets, accessible)).id();
        inventory.createInventory(id, owner, new ShelterInventoryRequest(beds, blankets));
        return new Site(id, owner);
    }

    private Proposal propose(int total, int elderly, int wheelchair) {
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = requests.createRequest(worker, new CreateAssistanceRequest("Demonstration request",
                total, elderly, wheelchair, null, null)).id();
        return new Proposal(request, worker, plans.generatePlan(request, worker));
    }

    private TransactionTemplate transaction() {
        return new TransactionTemplate(transactionManager);
    }

    private void cleanup(List<Proposal> proposals, List<Site> sites) {
        transaction().executeWithoutResult(status -> {
            for (Proposal proposal : proposals) {
                jdbc.update("delete from resource_transfer where plan_id in (select id from allocation_plan where request_id = ?)",
                        proposal.request);
                jdbc.update("delete from allocation where plan_id in (select id from allocation_plan where request_id = ?)",
                        proposal.request);
                jdbc.update("delete from allocation_plan where request_id = ?", proposal.request);
                jdbc.update("delete from assistance_request where id = ?", proposal.request);
                jdbc.update("delete from app_user where id = ?", proposal.worker);
            }
        for (Site site : sites) {
            jdbc.update("delete from shelter_inventory where shelter_id = ?", site.id);
            jdbc.update("delete from shelter where id = ?", site.id);
            jdbc.update("delete from app_user where id = ?", site.owner);
        }
    });
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void facilityIneligibleDonorCompletesTransferAndConfirmationThroughBothApprovalSequences(boolean allocationFirst) {
        Site a = site("Shelter A", 15, 5, false, true);
        Site b = site("Shelter B", 10, 10, true, true);
        Site c = site("Shelter C", 12, 30, false, false);
        Proposal proposal = propose(25, 5, 2);
        try {
            UUID transferId = view(proposal).transfers().getFirst().transferId();
            if (allocationFirst) {
                accept(proposal, a);
                accept(proposal, b);
                approvals.acceptIncomingTransfer(proposal.id(), transferId, a.owner);
                approvals.acceptOutgoingTransfer(proposal.id(), transferId, c.owner, true);
            } else {
                approvals.acceptIncomingTransfer(proposal.id(), transferId, a.owner);
                approvals.acceptOutgoingTransfer(proposal.id(), transferId, c.owner, true);
                accept(proposal, a);
                accept(proposal, b);
            }
            assertThat(view(proposal).status()).isEqualTo(PlanStatus.APPROVED);
            assertStock(c, 30, 0, 0, 10);

            execution.dispatch(proposal.id(), transferId, c.owner);
            execution.deliver(proposal.id(), transferId, a.owner);

            assertThat(view(proposal).status()).isEqualTo(PlanStatus.CONFIRMED);
            assertStock(a, 15, 15, 0, 0);
            assertStock(b, 10, 10, 0, 0);
            assertStock(c, 20, 0, 0, 0);
        } finally {
            cleanup(List.of(proposal), List.of(a, b, c));
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void facilityRemovalAllowedBeforeDonorCommitmentButBlockedDuringTransfer() {
        Site a = site("Recipient", 10, 0, false, true);
        Site c = site("Donor", 0, 15, false, true);
        Proposal proposal = propose(10, 0, 0);
        try {
            UUID transferId = view(proposal).transfers().getFirst().transferId();
            approvals.acceptIncomingTransfer(proposal.id(), transferId, a.owner);
            shelters.updateShelter(c.id, c.owner,
                    new ShelterRequest("Donor", "Donor", true, false, false));
            approvals.acceptOutgoingTransfer(proposal.id(), transferId, c.owner, true);

            assertThatThrownBy(() -> shelters.updateShelter(a.id, a.owner,
                    new ShelterRequest("Recipient", "Recipient", true, false, false)))
                    .isInstanceOf(InvalidBusinessOperationException.class)
                    .hasMessageContaining("Facilities are required");

            assertThatThrownBy(() -> shelters.updateShelter(c.id, c.owner,
                    new ShelterRequest("Donor", "Donor", false, false, false)))
                    .isInstanceOf(InvalidBusinessOperationException.class)
                    .hasMessageContaining("Facilities are required");
            shelters.updateShelter(c.id, c.owner,
                    new ShelterRequest("Updated donor", "Donor", true, false, false));
            assertThat(shelters.getShelterById(c.id).hasToilets()).isFalse();

            accept(proposal, a);
            execution.dispatch(proposal.id(), transferId, c.owner);
            execution.deliver(proposal.id(), transferId, a.owner);
            assertThat(view(proposal).status()).isEqualTo(PlanStatus.CONFIRMED);
        } finally {
            cleanup(List.of(proposal), List.of(a, c));
        }
    }

    @Test
    @Timeout(30)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentCompetingPlansWithIneligibleDonorCannotDoubleAllocateSurplus() throws Exception {
        // Both plans fit the beds. Only the donor's safe surplus is contested.
        Site a = site("Recipient A", 20, 0, false, true);
        Site c = site("Ineligible Donor", 5, 15, false, false);
        Proposal first = propose(10, 0, 0);
        Proposal second = propose(10, 0, 0);
        try {
            UUID route1 = signIncoming(first, a);
            UUID route2 = signIncoming(second, a);
            race(() -> approvals.acceptOutgoingTransfer(first.id(), route1, c.owner, true),
                    () -> approvals.acceptOutgoingTransfer(second.id(), route2, c.owner, true), "Insufficient transferable blankets");
            assertThat(view(second).transfers().getFirst().donorAcceptedAt()).isNull();
            assertThat(stock(a).protectedBeds()).isEqualTo(10);
            assertStock(c, 15, 0, 0, 10);
        } finally {
            cleanup(List.of(first, second), List.of(a, c));
        }
    }

    private record Site(UUID id, UUID owner) {
    }

    private record Proposal(UUID request, UUID worker, AllocationPlanResponse response) {
        UUID id() {
            return response.allocationPlanId();
        }
    }
}
