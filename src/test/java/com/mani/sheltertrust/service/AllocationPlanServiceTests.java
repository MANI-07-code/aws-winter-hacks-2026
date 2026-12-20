package com.mani.sheltertrust.service;

import com.mani.sheltertrust.allocation.DistanceProvider;
import com.mani.sheltertrust.allocation.SimulatedDistanceProvider;
import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.dto.request.CreateAssistanceRequest;
import com.mani.sheltertrust.dto.request.ShelterInventoryRequest;
import com.mani.sheltertrust.dto.request.ShelterRequest;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse.ProposedTransfer;
import com.mani.sheltertrust.dto.response.AllocationPlanResponse.ShelterAllocation;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.entities.ShelterInventory;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.enums.TransferStatus;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.exception.UnauthorizedOperationException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "sheltertrust.allocation.max-graph-elements=43")
@Import(AllocationPlanServiceTests.DemonstrationDistances.class)
@Transactional
class AllocationPlanServiceTests {
    private static final String DEMO_ORIGIN = "Demonstration request";

    @Autowired
    private AllocationPlanService service;
    @Autowired
    private AppUsersService users;
    @Autowired
    private AssistanceRequestService requests;
    @Autowired
    private ShelterService shelters;
    @Autowired
    private ShelterInventoryService inventory;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void demonstrationCalculatesAndPersistsPlansWithoutChangingInventory() {
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker, 25, 5, 2);
        UUID a = stock("Shelter A", 15, 5, false, true);
        UUID b = stock("Shelter B", 10, 30, true, true);
        stock("Shelter C", 12, 12, true, false);
        List<Map<String, Object>> before = inventoryRows();

        AllocationPlanResponse result = service.generatePlan(request, worker);
        entityManager.flush();

        assertThat(result.assistanceRequestId()).isEqualTo(request);
        assertThat(result.status()).isEqualTo(PlanStatus.PROPOSED);
        assertThat(result.totalPeople()).isEqualTo(25);
        assertThat(result.baselinePeople()).isEqualTo(15);
        assertThat(result.projectedAccommodatedPeople()).isEqualTo(25);
        assertThat(result.additionalAccommodatedPeople()).isEqualTo(10);
        assertThat(result.unmetDemand()).isZero();
        assertThat(result.unmetWheelchairRequirements()).isZero();
        assertThat(result.accommodationCoveragePercent()).isEqualByComparingTo("100.00");
        assertThat(result.allocations()).extracting(ShelterAllocation::shelterId, ShelterAllocation::people,
                        ShelterAllocation::wheelchairUsers, ShelterAllocation::distanceKm)
                .containsExactly(tuple(a, 15, 0, new BigDecimal("2.00")), tuple(b, 10, 2, new BigDecimal("4.00")));
        assertThat(result.transfers()).containsExactly(
                new ProposedTransfer(b, "Shelter B", a, "Shelter A", 10, TransferStatus.PROPOSED));
        assertThat(inventoryRows()).isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from allocation where plan_id = ?", Integer.class,
                result.allocationPlanId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select blankets from resource_transfer where plan_id = ?", Integer.class,
                result.allocationPlanId())).isEqualTo(10);
        assertThat(jdbc.queryForObject("select baseline_people from allocation_plan where id = ?", Integer.class,
                result.allocationPlanId())).isEqualTo(15);

        AllocationPlanResponse regenerated = service.generatePlan(request, worker);
        entityManager.flush();

        assertThat(regenerated.allocationPlanId()).isNotEqualTo(result.allocationPlanId());
        assertThat(regenerated.allocations()).isEqualTo(result.allocations());
        assertThat(regenerated.transfers()).isEqualTo(result.transfers());
        assertThat(statusOf(result.allocationPlanId())).isEqualTo(PlanStatus.SUPERSEDED.name());
        assertThat(statusOf(regenerated.allocationPlanId())).isEqualTo(PlanStatus.PROPOSED.name());
        assertThat(jdbc.queryForObject("select count(*) from allocation where plan_id in (?, ?)", Integer.class,
                result.allocationPlanId(), regenerated.allocationPlanId())).isEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from resource_transfer where plan_id in (?, ?)", Integer.class,
                result.allocationPlanId(), regenerated.allocationPlanId())).isEqualTo(2);
        assertThat(inventoryRows()).isEqualTo(before);
    }

    @Test
    void scenarioBFacilityIneligibleDonorSuppliesSurplusWithoutAccommodatingPeople() {
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker, 25, 5, 2);
        UUID a = stock("Shelter A", 15, 5, false, true);
        UUID b = stock("Shelter B", 10, 10, true, true);
        UUID c = stock("Shelter C", 12, 30, false, false);

        AllocationPlanResponse result = service.generatePlan(request, worker);

        assertThat(result.baselinePeople()).isEqualTo(15);
        assertThat(result.projectedAccommodatedPeople()).isEqualTo(25);
        assertThat(result.allocations()).extracting(ShelterAllocation::shelterId, ShelterAllocation::people,
                        ShelterAllocation::wheelchairUsers)
                .containsExactlyInAnyOrder(tuple(a, 15, 0), tuple(b, 10, 2));
        assertThat(result.transfers()).containsExactly(
                new ProposedTransfer(c, "Shelter C", a, "Shelter A", 10, TransferStatus.PROPOSED));
    }

    @Test
    void scenarioCPrefersIneligibleDonorOverCloserEligibleDonor() {
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker, 25, 5, 2);
        UUID a = stock("Shelter A", 15, 5, false, true);
        UUID b = stock("Shelter B", 10, 30, true, true);
        UUID c = stock("Shelter C", 12, 30, false, false);

        AllocationPlanResponse result = service.generatePlan(request, worker);

        assertThat(result.baselinePeople()).isEqualTo(15);
        assertThat(result.projectedAccommodatedPeople()).isEqualTo(25);
        assertThat(result.allocations()).extracting(ShelterAllocation::shelterId, ShelterAllocation::people,
                        ShelterAllocation::wheelchairUsers)
                .containsExactlyInAnyOrder(tuple(a, 15, 0), tuple(b, 10, 2));
        assertThat(result.transfers()).containsExactly(
                new ProposedTransfer(c, "Shelter C", a, "Shelter A", 10, TransferStatus.PROPOSED));
    }

    @Test
    void plansFromCurrentStockAndLeavesReservationsHoldsAndTimestampsUntouched() {
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker, 9, 0, 0);
        UUID donor = stock("Shelter B", 3, 10, true, true);
        UUID recipient = stock("Shelter A", 8, 3, false, true);
        assertThat(entityManager.find(ShelterInventory.class, donor).getReservedBeds()).isZero();
        jdbc.update("update shelter_inventory set reserved_beds = 1, outgoing_held = 2 where shelter_id = ?", donor);
        jdbc.update("update shelter_inventory set reserved_beds = 1, outgoing_held = 1 where shelter_id = ?", recipient);
        List<Map<String, Object>> before = inventoryRows();

        AllocationPlanResponse plan = service.generatePlan(request, worker);
        entityManager.flush();

        assertThat(plan.baselinePeople()).isEqualTo(3);
        assertThat(plan.projectedAccommodatedPeople()).isEqualTo(8);
        assertThat(plan.transfers()).containsExactly(
                new ProposedTransfer(donor, "Shelter B", recipient, "Shelter A", 5, TransferStatus.PROPOSED));
        assertThat(inventoryRows()).isEqualTo(before);
    }

    @Test
    void reportsDemandCoverageAndUnmetWheelchairRequirementsFromThePlan() {
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker, 3, 2, 2);
        stock("Shelter A", 3, 3, false, true);

        AllocationPlanResponse result = service.generatePlan(request, worker);
        assertThat(result.baselinePeople()).isEqualTo(1);
        assertThat(result.projectedAccommodatedPeople()).isEqualTo(1);
        assertThat(result.additionalAccommodatedPeople()).isZero();
        assertThat(result.unmetDemand()).isEqualTo(2);
        assertThat(result.unmetWheelchairRequirements()).isEqualTo(2);
        assertThat(result.accommodationCoveragePercent()).isEqualByComparingTo("33.33");
        assertThat(result.transfers()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = PlanStatus.class, names = {"APPROVED", "CONFIRMED"})
    void doesNotReplaceApprovedOrConfirmedPlans(PlanStatus status) {
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker, 1, 0, 0);
        AllocationPlanResponse proposal = service.generatePlan(request, worker);
        jdbc.update("""
                update allocation_plan set status = ?,
                    confirmed_at = case when ? = 'CONFIRMED' then now() else null end
                where id = ?
                """, status.name(), status.name(), proposal.allocationPlanId());

        assertThatThrownBy(() -> service.generatePlan(request, worker))
                .isInstanceOf(InvalidBusinessOperationException.class);
        assertThat(statusOf(proposal.allocationPlanId())).isEqualTo(status.name());
        assertThat(countPlans(request)).isEqualTo(1);
    }

    @Test
    void requiresAnExistingRequestAndAnOwningOutreachWorker() {
        UUID owner = user(Role.OUTREACH_WORKER);
        UUID anotherWorker = user(Role.OUTREACH_WORKER);
        UUID coordinator = user(Role.COORDINATOR);
        UUID request = request(owner, 1, 0, 0);
        assertThatThrownBy(() -> service.generatePlan(UUID.randomUUID(), owner))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.generatePlan(request, anotherWorker))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThatThrownBy(() -> service.generatePlan(request, coordinator))
                .isInstanceOf(UnauthorizedOperationException.class);
        jdbc.update("update app_user set role = 'COORDINATOR' where id = ?", owner);
        entityManager.clear();
        assertThatThrownBy(() -> service.generatePlan(request, owner))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThat(countPlans(request)).isZero();
    }

    @Test
    void configuredGraphLimitRejectsRegenerationWithoutSupersedingTheExistingPlan() {
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker, 1, 0, 0);
        stock("Shelter A", 1, 0, false, true);
        stock("Shelter B", 1, 2, false, true);
        UUID original = service.generatePlan(request, worker).allocationPlanId();
        stock("Shelter C", 1, 0, false, true);
        List<Map<String, Object>> before = inventoryRows();

        assertThatThrownBy(() -> service.generatePlan(request, worker))
                .isInstanceOf(InvalidBusinessOperationException.class)
                .hasMessageContaining("limit of 43");
        assertThat(countPlans(request)).isEqualTo(1);
        assertThat(statusOf(original)).isEqualTo(PlanStatus.PROPOSED.name());
        assertThat(inventoryRows()).isEqualTo(before);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rejectsCachedOutreachWorkerAfterAnotherTransactionCommitsARoleChange() {
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker, 1, 0, 0);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
                AppUsers cached = entityManager.find(AppUsers.class, worker);
                assertThat(cached.getRole()).isEqualTo(Role.OUTREACH_WORKER);

                Future<Integer> roleChange = executor.submit(() -> transaction.execute(write ->
                        jdbc.update("update app_user set role = 'COORDINATOR' where id = ?", worker)));
                try {
                    assertThat(roleChange.get(10, TimeUnit.SECONDS)).isEqualTo(1);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                } catch (ExecutionException | TimeoutException failure) {
                    throw new AssertionError(failure);
                }

                assertThat(jdbc.queryForObject("select role from app_user where id = ?", String.class, worker))
                        .isEqualTo(Role.COORDINATOR.name());
                assertThat(cached.getRole()).isEqualTo(Role.OUTREACH_WORKER);
                service.generatePlan(request, worker);
            })).isInstanceOf(UnauthorizedOperationException.class);
            assertThat(countPlans(request)).isZero();
        } finally {
            deletePlanFixtures(request, worker);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentGenerationSerializesOnTheRequestAndLeavesOneActivePlan() throws Exception {
        UUID worker = user(Role.OUTREACH_WORKER);
        UUID request = request(worker, 1, 0, 0);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<AllocationPlanResponse> pending = transaction.execute(status -> {
                service.generatePlan(request, worker);
                Future<AllocationPlanResponse> requestPlan = executor.submit(() -> service.generatePlan(request, worker));
                assertThat(awaitRequestLock()).isTrue();
                assertThat(requestPlan.isDone()).isFalse();
                return requestPlan;
            });

            AllocationPlanResponse latest = pending.get(10, TimeUnit.SECONDS);
            assertThat(statusOf(latest.allocationPlanId())).isEqualTo(PlanStatus.PROPOSED.name());
            assertThat(jdbc.queryForList("select status from allocation_plan where request_id = ?", String.class,
                    request)).containsExactlyInAnyOrder("PROPOSED", "SUPERSEDED");
        } finally {
            deletePlanFixtures(request, worker);
        }
    }

    private void deletePlanFixtures(UUID request, UUID worker) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("delete from resource_transfer where plan_id in (select id from allocation_plan where request_id = ?)",
                    request);
            jdbc.update("delete from allocation where plan_id in (select id from allocation_plan where request_id = ?)",
                    request);
            jdbc.update("delete from allocation_plan where request_id = ?", request);
            jdbc.update("delete from assistance_request where id = ?", request);
            jdbc.update("delete from app_user where id = ?", worker);
        });
    }

    private boolean awaitRequestLock() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    select exists (select 1 from pg_locks where locktype = 'transactionid' and not granted
                        and pg_backend_pid() = any(pg_blocking_pids(pid)))
                    """, Boolean.class))) {
                return true;
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }
        return false;
    }

    private List<Map<String, Object>> inventoryRows() {
        return jdbc.queryForList("""
                select shelter_id, beds, blankets, reserved_beds, outgoing_held, updated_at
                from shelter_inventory order by shelter_id
                """);
    }

    private UUID user(Role role) {
        return users.createUser(new CreateAppUserRequest("Fixture", UUID.randomUUID() + "@example.test",
                null, null, role)).id();
    }

    private UUID request(UUID worker, int demand, int elderly, int wheelchair) {
        return requests.createRequest(worker, new CreateAssistanceRequest(DEMO_ORIGIN,
                demand, elderly, wheelchair, null, null)).id();
    }

    private UUID stock(String name, int beds, int blankets, boolean accessible, boolean toilets) {
        UUID coordinator = user(Role.COORDINATOR);
        UUID id = shelters.registerShelter(coordinator, new ShelterRequest(name, name, true, toilets, accessible)).id();
        inventory.createInventory(id, coordinator, new ShelterInventoryRequest(beds, blankets));
        return id;
    }

    private String statusOf(UUID plan) {
        return jdbc.queryForObject("select status from allocation_plan where id = ?", String.class, plan);
    }

    private int countPlans(UUID request) {
        return jdbc.queryForObject("select count(*) from allocation_plan where request_id = ?", Integer.class, request);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class DemonstrationDistances {
        @Bean
        @Primary
        DistanceProvider demonstrationDistanceProvider() {
            Map<String, BigDecimal> requestDistances = Map.of("Shelter A", BigDecimal.valueOf(2),
                    "Shelter B", BigDecimal.valueOf(4), "Shelter C", BigDecimal.valueOf(6));
            DistanceProvider simulatedRoutes = new SimulatedDistanceProvider();
            return (origin, destination) -> {
                if (destination.equals("Shelter A") && origin.equals("Shelter B")) return BigDecimal.ONE;
                if (destination.equals("Shelter A") && origin.equals("Shelter C")) return BigDecimal.TEN;
                return origin.equals(DEMO_ORIGIN) && requestDistances.containsKey(destination)
                        ? requestDistances.get(destination) : simulatedRoutes.distanceKm(origin, destination);
            };
        }
    }
}
