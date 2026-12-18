package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.dto.request.CreateAssistanceRequest;
import com.mani.sheltertrust.dto.request.ShelterInventoryRequest;
import com.mani.sheltertrust.dto.request.ShelterRequest;
import com.mani.sheltertrust.dto.response.AppUserResponse;
import com.mani.sheltertrust.dto.response.AssistanceRequestResponse;
import com.mani.sheltertrust.dto.response.ShelterInventoryResponse;
import com.mani.sheltertrust.dto.response.ShelterResponse;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import com.mani.sheltertrust.exception.InvalidBusinessOperationException;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import com.mani.sheltertrust.exception.UnauthorizedOperationException;
import com.mani.sheltertrust.repositories.AppUsersRepository;
import com.mani.sheltertrust.repositories.ShelterInventoryRepository;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Transactional
class ShelterTrustServiceTests {
    private static final ShelterRequest SHELTER = new ShelterRequest("Winter shelter", "North hall", true, true, false);

    @Autowired
    private AppUsersService users;
    @Autowired
    private ShelterService shelters;
    @Autowired
    private ShelterInventoryService inventory;
    @Autowired
    private AssistanceRequestService assistance;
    @Autowired
    private AppUsersRepository userRepository;
    @Autowired
    private ShelterInventoryRepository inventoryRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void createsReadsAndListsUsersWithSaltedPasswordHashes() {
        String testPassword = "fixture password";
        String email = uniqueEmail();
        CreateAppUserRequest request = new CreateAppUserRequest(
                "Worker", email.toUpperCase(Locale.ROOT), testPassword, "+14165551234", Role.OUTREACH_WORKER);
        AppUserResponse first = users.createUser(request);
        AppUserResponse second = users.createUser(new CreateAppUserRequest(
                "Other worker", uniqueEmail(), testPassword, null, Role.OUTREACH_WORKER));

        String firstHash = userRepository.findById(first.id()).orElseThrow().getPasswordHash();
        String secondHash = userRepository.findById(second.id()).orElseThrow().getPasswordHash();
        assertThat(firstHash).isNotBlank().isNotEqualTo(testPassword).isNotEqualTo(secondHash);
        assertThat(Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8().matches(testPassword, firstHash)).isTrue();
        assertThat(request.toString()).doesNotContain(testPassword);
        assertThat(first.email()).isEqualTo(email);
        assertThat(first.createdAt()).isNotNull();
        assertThat(users.getUserById(first.id()).id()).isEqualTo(first.id());
        assertThat(users.listUsers()).extracting(AppUserResponse::id).contains(first.id(), second.id());
        assertThatThrownBy(() -> users.createUser(new CreateAppUserRequest(
                "Duplicate", email, null, null, Role.COORDINATOR)))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void rejectsMalformedUsersAndAllowsOmittingThePassword() {
        UUID coordinatorId = createUser(Role.COORDINATOR);
        assertThat(userRepository.findById(coordinatorId).orElseThrow().getPasswordHash()).isNull();

        assertThatThrownBy(() -> users.createUser(new CreateAppUserRequest(
                "Worker", "invalid-email", null, null, Role.OUTREACH_WORKER)))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> users.createUser(new CreateAppUserRequest(
                "Worker", uniqueEmail(), "   ", null, Role.OUTREACH_WORKER)))
                .isInstanceOf(ConstraintViolationException.class);
    }

@Test
    void validatesNormalizedAsciiEmailAndRejectsUnicodeBeforePersistence() {
        String asciiEmail = "FIXTURE-I-" + uniqueEmail();
        AppUserResponse created = users.createUser(new CreateAppUserRequest(
                "Worker", asciiEmail, null, null, Role.OUTREACH_WORKER));

        assertThat(created.email()).isEqualTo(asciiEmail.toLowerCase(Locale.ROOT));

        String expandingLocalPart = String.valueOf((char) 0x0130).repeat(33);
        String kelvinSign = String.valueOf((char) 0x212A);
        for (String localPart : new String[]{expandingLocalPart, kelvinSign}) {
            CreateAppUserRequest request = new CreateAppUserRequest(
                    "Worker", localPart + "@example.test",
                    null, null, Role.OUTREACH_WORKER);
            assertThatThrownBy(() -> users.createUser(request))
                    .isInstanceOf(ConstraintViolationException.class)
                    .hasMessageContaining("createUser.request.email")
                    .hasMessageContaining("printable ASCII");
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rejectsConcurrentUserCreationWithCaseVariants() throws Exception {
        String email = uniqueEmail();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<AppUserResponse> duplicate = transaction.execute(status -> {
                users.createUser(new CreateAppUserRequest("First", email, null, null, Role.OUTREACH_WORKER));
                Future<AppUserResponse> attempt = executor.submit(() -> users.createUser(
                        new CreateAppUserRequest("Second", email.toUpperCase(Locale.ROOT), null, null,
                                Role.OUTREACH_WORKER)));
                assertThat(awaitWaitingTransaction()).isTrue();
                return attempt;
            });

            assertThatThrownBy(() -> duplicate.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(DuplicateResourceException.class);
            assertThat(jdbc.queryForObject("select count(*) from app_user where email = ?", Integer.class, email))
                    .isEqualTo(1);
        } finally {
            jdbc.update("delete from app_user where email = ?", email);
        }
    }

    @Test
    void assignedCoordinatorCanRegisterReadListAndUpdateShelter() {
        UUID coordinatorId = createUser(Role.COORDINATOR);
        ShelterResponse created = shelters.registerShelter(coordinatorId, SHELTER);
        ShelterResponse updated = shelters.updateShelter(created.id(), coordinatorId,
                new ShelterRequest("Updated shelter", "West hall", false, true, true));

        assertThat(updated.coordinatorId()).isEqualTo(coordinatorId);
        assertThat(updated.name()).isEqualTo("Updated shelter");
        assertThat(updated.hasWater()).isFalse();
        assertThat(updated.wheelchairAccessible()).isTrue();
        assertThat(updated.updatedAt()).isAfterOrEqualTo(created.updatedAt());
        assertThat(shelters.getShelterById(created.id()).location()).isEqualTo("West hall");
        assertThat(shelters.listShelters()).extracting(ShelterResponse::id).contains(created.id());
    }

    @Test
    void rejectsWrongRoleDuplicateAndNonOwnerShelterOperations() {
        UUID coordinatorId = createUser(Role.COORDINATOR);
        UUID otherCoordinatorId = createUser(Role.COORDINATOR);
        UUID workerId = createUser(Role.OUTREACH_WORKER);
        UUID shelterId = shelters.registerShelter(coordinatorId, SHELTER).id();

        assertThatThrownBy(() -> shelters.registerShelter(workerId, SHELTER))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThatThrownBy(() -> shelters.registerShelter(coordinatorId, SHELTER))
                .isInstanceOf(DuplicateResourceException.class);
        assertThatThrownBy(() -> shelters.registerShelter(otherCoordinatorId,
                new ShelterRequest("", "West hall", false, true, true)))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> shelters.updateShelter(shelterId, otherCoordinatorId, SHELTER))
                .isInstanceOf(UnauthorizedOperationException.class);
    }

    @Test
    void createsInventoryAndUsesEntityCalculationsWhilePreservingSystemManagedCounts() {
        UUID coordinatorId = createUser(Role.COORDINATOR);
        UUID shelterId = shelters.registerShelter(coordinatorId, SHELTER).id();
        ShelterInventoryResponse created = inventory.createInventory(
                shelterId, coordinatorId, new ShelterInventoryRequest(10, 20));
        assertThat(created.reservedBeds()).isZero();
        assertThat(created.outgoingHeld()).isZero();

        var stock = inventoryRepository.findByShelterIdForUpdate(shelterId).orElseThrow();
        stock.setReservedBeds(3);
        stock.setOutgoingHeld(2);
        ShelterInventoryResponse updated = inventory.updateInventory(
                shelterId, coordinatorId, new ShelterInventoryRequest(12, 22));

        assertThat(updated.reservedBeds()).isEqualTo(3);
        assertThat(updated.outgoingHeld()).isEqualTo(2);
        assertThat(updated.availableBeds()).isEqualTo(9);
        assertThat(updated.availableBlankets()).isEqualTo(17);
        assertThat(updated.usableCapacity()).isEqualTo(9);
        assertThat(updated.transferableBlankets()).isEqualTo(8);
        assertThat(inventory.getInventory(shelterId).beds()).isEqualTo(12);
    }

    @Test
    void rejectsInvalidInventoryWritesAndProtectsReservationsAndHolds() {
        UUID coordinatorId = createUser(Role.COORDINATOR);
        UUID otherCoordinatorId = createUser(Role.COORDINATOR);
        UUID shelterId = shelters.registerShelter(coordinatorId, SHELTER).id();
        ShelterInventoryRequest stock = new ShelterInventoryRequest(10, 20);

        assertThatThrownBy(() -> inventory.createInventory(shelterId, otherCoordinatorId, stock))
                .isInstanceOf(UnauthorizedOperationException.class);
        inventory.createInventory(shelterId, coordinatorId, stock);
        var reserved = inventoryRepository.findByShelterIdForUpdate(shelterId).orElseThrow();
        reserved.setReservedBeds(4);
        reserved.setOutgoingHeld(3);
        inventoryRepository.flush();

        assertThatThrownBy(() -> inventory.createInventory(shelterId, coordinatorId, stock))
                .isInstanceOf(DuplicateResourceException.class);
        assertThatThrownBy(() -> inventory.updateInventory(shelterId, otherCoordinatorId, stock))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThatThrownBy(() -> inventory.updateInventory(
                shelterId, coordinatorId, new ShelterInventoryRequest(-1, 20)))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> inventory.updateInventory(
                shelterId, coordinatorId, new ShelterInventoryRequest(3, 20)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("Beds");
        assertThatThrownBy(() -> inventory.updateInventory(
                shelterId, coordinatorId, new ShelterInventoryRequest(10, 6)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("Blankets");
        assertThat(inventory.getInventory(shelterId).blankets()).isEqualTo(20);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void inventoryUpdateWaitsForConcurrentReservationsAndChecksTheCommittedCounts() throws Exception {
        UUID coordinatorId = createUser(Role.COORDINATOR);
        UUID shelterId = shelters.registerShelter(coordinatorId, SHELTER).id();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            inventory.createInventory(shelterId, coordinatorId, new ShelterInventoryRequest(10, 20));
            Future<ShelterInventoryResponse> pending = transaction.execute(status -> {
                var stock = inventoryRepository.findByShelterIdForUpdate(shelterId).orElseThrow();
                stock.setReservedBeds(8);
                Future<ShelterInventoryResponse> update = executor.submit(() -> inventory.updateInventory(
                        shelterId, coordinatorId, new ShelterInventoryRequest(7, 20)));
                assertThat(awaitWaitingTransaction()).isTrue();
                assertThat(update.isDone()).isFalse();
                return update;
            });

            assertThatThrownBy(() -> pending.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(InvalidBusinessOperationException.class);
            ShelterInventoryResponse result = inventory.getInventory(shelterId);
            assertThat(result.beds()).isEqualTo(10);
            assertThat(result.reservedBeds()).isEqualTo(8);
        } finally {
            executor.shutdownNow();
            try {
                assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
            } finally {
                transaction.executeWithoutResult(status -> {
                    jdbc.update("delete from shelter_inventory where shelter_id = ?", shelterId);
                    jdbc.update("delete from shelter where id = ?", shelterId);
                    jdbc.update("delete from app_user where id = ?", coordinatorId);
                });
            }
        }
    }

@Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void refreshesPreloadedInventoryAndRetainsCommittedReservationsAndHolds() {
        UUID coordinatorId = createUser(Role.COORDINATOR);
        UUID shelterId = shelters.registerShelter(coordinatorId, SHELTER).id();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            inventory.createInventory(shelterId, coordinatorId, new ShelterInventoryRequest(10, 20));
            transaction.executeWithoutResult(status -> {
                var preloaded = inventoryRepository.findById(shelterId).orElseThrow();
                assertThat(preloaded.getReservedBeds()).isZero();

                try {
                    int updatedRows = executor.submit(() -> jdbc.update(
                            "update shelter_inventory set reserved_beds = 8, outgoing_held = 2 where shelter_id = ?",
                            shelterId)).get(10, TimeUnit.SECONDS);
                    assertThat(updatedRows).isEqualTo(1);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                } catch (ExecutionException | TimeoutException failure) {
                    throw new AssertionError(failure);
                }

                ShelterInventoryResponse updated = inventory.updateInventory(
                        shelterId, coordinatorId, new ShelterInventoryRequest(9, 20));
                assertThat(updated.reservedBeds()).isEqualTo(8);
                assertThat(updated.outgoingHeld()).isEqualTo(2);
            });

            assertThatThrownBy(() -> inventory.updateInventory(
                    shelterId, coordinatorId, new ShelterInventoryRequest(7, 20)))
                    .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("Beds");
            assertThatThrownBy(() -> inventory.updateInventory(
                    shelterId, coordinatorId, new ShelterInventoryRequest(9, 9)))
                    .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("Blankets");

            ShelterInventoryResponse persisted = inventory.getInventory(shelterId);
            assertThat(persisted.beds()).isEqualTo(9);
            assertThat(persisted.blankets()).isEqualTo(20);
            assertThat(persisted.reservedBeds()).isEqualTo(8);
            assertThat(persisted.outgoingHeld()).isEqualTo(2);
        } finally {
            transaction.executeWithoutResult(status -> {
                jdbc.update("delete from shelter_inventory where shelter_id = ?", shelterId);
                jdbc.update("delete from shelter where id = ?", shelterId);
                jdbc.update("delete from app_user where id = ?", coordinatorId);
            });
        }
    }

    @Test
    void createsAndFiltersAssistanceRequestsWithOverlappingGroups() {
        UUID workerId = createUser(Role.OUTREACH_WORKER);
        UUID otherWorkerId = createUser(Role.OUTREACH_WORKER);
        CreateAssistanceRequest input = new CreateAssistanceRequest("Front entrance", 5, 4, 3, null, "Overlapping counts");
        AssistanceRequestResponse created = assistance.createRequest(workerId, input);
        UUID otherRequestId = assistance.createRequest(otherWorkerId, input).id();

        assertThat(created.elderlyCount()).isEqualTo(4);
        assertThat(created.wheelchairUsers()).isEqualTo(3);
        assertThat(created.workerId()).isEqualTo(workerId);
        assertThat(assistance.getRequestById(created.id()).location()).isEqualTo("Front entrance");
        assertThat(assistance.listRequests()).extracting(AssistanceRequestResponse::id)
                .contains(created.id(), otherRequestId);
        assertThat(assistance.listRequestsByWorker(workerId)).extracting(AssistanceRequestResponse::id)
                .containsExactly(created.id());
    }

    @Test
    void rejectsInvalidAssistanceRequestRolesAndCounts() {
        UUID workerId = createUser(Role.OUTREACH_WORKER);
        UUID coordinatorId = createUser(Role.COORDINATOR);
        assertThatThrownBy(() -> assistance.createRequest(coordinatorId,
                new CreateAssistanceRequest("Entrance", 5, 1, 1, 0, null)))
                .isInstanceOf(UnauthorizedOperationException.class);
        assertThatThrownBy(() -> assistance.createRequest(workerId,
                new CreateAssistanceRequest("Entrance", 0, 0, 0, null, null)))
                .isInstanceOf(ConstraintViolationException.class);
        assertThatThrownBy(() -> assistance.createRequest(workerId,
                new CreateAssistanceRequest("Entrance", 5, 6, 0, null, null)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("Elderly");
        assertThatThrownBy(() -> assistance.createRequest(workerId,
                new CreateAssistanceRequest("Entrance", 5, 0, 6, null, null)))
                .isInstanceOf(InvalidBusinessOperationException.class).hasMessageContaining("Wheelchair");
    }

    @Test
    void reportsMissingResources() {
        UUID missing = UUID.randomUUID();
        assertThatThrownBy(() -> users.getUserById(missing)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> shelters.getShelterById(missing)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> inventory.getInventory(missing)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> assistance.getRequestById(missing)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> assistance.listRequestsByWorker(missing)).isInstanceOf(ResourceNotFoundException.class);
    }

    private UUID createUser(Role role) {
        return users.createUser(new CreateAppUserRequest("Test user", uniqueEmail(), null, null, role)).id();
    }

    private static String uniqueEmail() {
        return UUID.randomUUID() + "@example.test";
    }

    private boolean awaitWaitingTransaction() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Boolean waiting = jdbc.queryForObject("""
                    select exists (
                        select 1 from pg_locks
                        where locktype = 'transactionid' and not granted
                          and pg_backend_pid() = any(pg_blocking_pids(pid))
                    )
                    """, Boolean.class);
            if (Boolean.TRUE.equals(waiting)) {
                return true;
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for the inventory lock", interrupted);
            }
        }
        return false;
    }
}
