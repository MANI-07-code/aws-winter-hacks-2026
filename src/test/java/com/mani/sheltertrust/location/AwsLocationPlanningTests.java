package com.mani.sheltertrust.location;

import com.mani.sheltertrust.allocation.AllocationEngine;
import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.dto.request.CreateAssistanceRequest;
import com.mani.sheltertrust.dto.request.RequestLocationUpdate;
import com.mani.sheltertrust.dto.request.ShelterInventoryRequest;
import com.mani.sheltertrust.dto.request.ShelterRequest;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.service.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.geoplaces.GeoPlacesClient;
import software.amazon.awssdk.services.georoutes.GeoRoutesClient;
import software.amazon.awssdk.services.georoutes.model.CalculateRouteMatrixRequest;
import software.amazon.awssdk.services.georoutes.model.CalculateRouteMatrixResponse;
import software.amazon.awssdk.services.georoutes.model.RouteMatrixEntry;
import software.amazon.awssdk.services.georoutes.model.CalculateRoutesRequest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "sheltertrust.location.provider=aws", "sheltertrust.location.aws-region=ap-south-1"
})
class AwsLocationPlanningTests {
    @Autowired private AppUsersService users;
    @Autowired private AssistanceRequestService requests;
    @Autowired private ShelterService shelters;
    @Autowired private ShelterInventoryService inventories;
    @Autowired private AllocationPlanService plans;
    @Autowired private PlanQueryService history;
    @Autowired private AllocationApprovalService approvals;
    @Autowired private AllocationEngine engine;
    @Autowired private com.mani.sheltertrust.web.AllocationPlanController planController;
    @Autowired private Region region;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @MockitoBean private GeoRoutesClient routes;
    @MockitoBean private GeoPlacesClient places;

    private final List<UUID> fixtureUsers = new ArrayList<>();

    @AfterEach
    void cleanFixtures() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            for (UUID user : fixtureUsers) {
                jdbc.update("delete from resource_transfer where plan_id in (select p.id from allocation_plan p "
                        + "join assistance_request r on r.id=p.request_id where r.worker_id=?)", user);
                jdbc.update("delete from allocation where plan_id in (select p.id from allocation_plan p "
                        + "join assistance_request r on r.id=p.request_id where r.worker_id=?)", user);
                jdbc.update("delete from allocation_plan where request_id in (select id from assistance_request where worker_id=?)", user);
                jdbc.update("delete from assistance_request where worker_id=?", user);
            }
            for (UUID user : fixtureUsers) {
                jdbc.update("delete from shelter_inventory where shelter_id in (select id from shelter where coordinator_id=?)", user);
                jdbc.update("delete from shelter where coordinator_id=?", user);
                jdbc.update("delete from app_user where id=?", user);
            }
        });
    }

    @Test
    void awsModeRequiresCoordinatesAndRejectsAmbientTransactions() {
        assertThat(engine.distanceSource()).isEqualTo(DistanceSource.AWS_ROAD);
        assertThat(region).isEqualTo(Region.AP_SOUTH_1);
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID coordinator = user(Role.COORDINATOR);
        assertThatThrownBy(() -> requests.createRequest(worker,
                new CreateAssistanceRequest("Legacy address", 25, 5, 2, null, null)))
                .isInstanceOfSatisfying(LocationFailure.class,
                        issue -> assertThat(issue.kind()).isEqualTo(LocationFailure.Kind.COORDINATES_REQUIRED));
        assertThatThrownBy(() -> shelters.registerShelter(coordinator,
                new ShelterRequest("Legacy shelter", "Unverified address", true, true, true)))
                .isInstanceOfSatisfying(LocationFailure.class,
                        issue -> assertThat(issue.kind()).isEqualTo(LocationFailure.Kind.COORDINATES_REQUIRED));
        UUID request = request(worker);
        assertThatThrownBy(() -> new TransactionTemplate(transactions).execute(status -> plans.generatePlan(request, worker)))
                .hasMessageContaining("outside an existing transaction");
        verifyNoInteractions(routes, places);
    }

    @Test
    void awsPlanKeepsDemonstrationPrioritiesAndHistoryAfterLocationMoves() {
        Site recipient = site("Fictional A", 15, 5, false, true, 31);
        Site donor = site("Fictional B", 10, 30, true, true, 32);
        site("Fictional C", 50, 50, true, false, 33);
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker);
        when(routes.calculateRouteMatrix(any(CalculateRouteMatrixRequest.class))).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return matrix(call.getArgument(0));
        });

        var proposal = plans.generatePlan(request, worker);
        assertThat(proposal.distanceSource()).isEqualTo(DistanceSource.AWS_ROAD);
        assertThat(proposal.baselinePeople()).isEqualTo(15);
        assertThat(proposal.projectedAccommodatedPeople()).isEqualTo(25);
        assertThat(proposal.allocations()).hasSize(2);
        assertThat(proposal.allocations().stream().filter(row -> row.shelterId().equals(donor.id())).findFirst()
                .orElseThrow().wheelchairUsers()).isEqualTo(2);
        assertThat(proposal.transfers()).singleElement().satisfies(transfer -> {
            assertThat(transfer.donorId()).isEqualTo(donor.id());
            assertThat(transfer.recipientId()).isEqualTo(recipient.id());
            assertThat(transfer.blankets()).isEqualTo(10);
        });
        assertThat(proposal.allocations().getFirst().distanceKm()).isEqualByComparingTo(new BigDecimal("1.23"));

        var current = history.getOwn(proposal.allocationPlanId(), worker);
        assertThat(current.routingInputsCurrent()).isTrue();
        assertThat(current.projection().allocations()).allSatisfy(row -> assertThat(row.distanceKm()).isNull());
        var principal = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("fixture")
                .header("alg", "none").subject(worker.toString()).build();
        String noRoute = LocationFailure.Kind.ROUTE_UNREACHABLE.name();
        when(routes.calculateRoutes(any(CalculateRoutesRequest.class)))
                .thenReturn(software.amazon.awssdk.services.georoutes.model.CalculateRoutesResponse.builder().build())
                .thenAnswer(call -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    CalculateRoutesRequest input = call.getArgument(0);
                    assertThat(input.destination()).containsExactly(31.0, 11.0);
                    return software.amazon.awssdk.services.georoutes.model.CalculateRoutesResponse.builder()
                            .routes(software.amazon.awssdk.services.georoutes.model.Route.builder()
                                    .summary(software.amazon.awssdk.services.georoutes.model.RouteSummary.builder()
                                            .distance(12345L).build()).build()).build();
                });
        assertThatThrownBy(() -> planController.roadDistance(principal, proposal.allocationPlanId(), recipient.id()))
                .isInstanceOfSatisfying(LocationFailure.class, issue -> assertThat(issue.kind().name()).isEqualTo(noRoute));
        var road = planController.roadDistance(principal, proposal.allocationPlanId(), recipient.id());
        assertThat(road.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(road.getBody().distanceKm()).isEqualByComparingTo("12.345");
        assertThat(history.getOwn(proposal.allocationPlanId(), worker).projection().allocations())
                .allSatisfy(row -> assertThat(row.distanceKm()).isNull());
        var allocation = current.workflow().allocations().stream().filter(row -> row.shelterId().equals(recipient.id()))
                .findFirst().orElseThrow();
        shelters.updateShelter(recipient.id(), recipient.owner(),
                new ShelterRequest("Fictional A", "Corrected address", true, true, false, 12.0, 31.0));
        var historical = history.getOwn(proposal.allocationPlanId(), worker);
        assertThat(historical.routingInputsCurrent()).isFalse();
        assertThat(historical.projection()).isEqualTo(current.projection());
        assertThatThrownBy(() -> approvals.acceptAllocation(proposal.allocationPlanId(), allocation.allocationId(), recipient.owner()))
                .isInstanceOfSatisfying(LocationFailure.class,
                        issue -> assertThat(issue.kind()).isEqualTo(LocationFailure.Kind.LOCATION_STALE));
        assertThat(inventories.getInventory(recipient.id()).reservedBeds()).isZero();
    }

    @Test
    void changeDuringExternalRoutingLeavesNoStaleProposal() {
        site("Fictional A", 15, 5, false, true, 31);
        site("Fictional B", 10, 30, true, true, 32);
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker);
        AtomicBoolean moved = new AtomicBoolean();
        when(routes.calculateRouteMatrix(any(CalculateRouteMatrixRequest.class))).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            if (moved.compareAndSet(false, true)) {
                requests.updateOwnLocation(request, worker, new RequestLocationUpdate("Corrected intake", 12.0, 29.0));
            }
            return matrix(call.getArgument(0));
        });

        assertThatThrownBy(() -> plans.generatePlan(request, worker))
                .isInstanceOfSatisfying(LocationFailure.class,
                        issue -> assertThat(issue.kind()).isEqualTo(LocationFailure.Kind.LOCATION_STALE));
        assertThat(moved).isTrue();
        assertThat(history.listOwn(request, worker)).isEmpty();
        verify(routes, never()).calculateRoutes(any(CalculateRoutesRequest.class));
    }

    private UUID request(UUID worker) {
        return requests.createRequest(worker,
                new CreateAssistanceRequest("Verified intake", 25, 5, 2, null, null, 10.0, 30.0)).id();
    }

    private Site site(String name, int beds, int blankets, boolean accessible, boolean toilets, double longitude) {
        UUID coordinator = user(Role.COORDINATOR);
        UUID id = shelters.registerShelter(coordinator, new ShelterRequest(name,
                name + " verified location", true, toilets, accessible, 11.0, longitude)).id();
        inventories.createInventory(id, coordinator, new ShelterInventoryRequest(beds, blankets));
        return new Site(id, coordinator);
    }

    private UUID user(Role role) {
        UUID id = users.createUser(new CreateAppUserRequest("AWS fixture", UUID.randomUUID() + "@example.test",
                null, null, role)).id();
        fixtureUsers.add(id);
        return id;
    }

    private static CalculateRouteMatrixResponse matrix(CalculateRouteMatrixRequest request) {
        var row = request.destinations().stream().map(ignored -> RouteMatrixEntry.builder().distance(1234L).duration(5L).build()).toList();
        return CalculateRouteMatrixResponse.builder().routeMatrix(request.origins().stream().map(ignored -> row).toList())
                .errorCount(0).build();
    }

    private record Site(UUID id, UUID owner) {}
}
