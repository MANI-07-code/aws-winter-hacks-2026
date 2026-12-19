package com.mani.sheltertrust.service;

import com.mani.sheltertrust.dto.request.CreateAppUserRequest;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.DuplicateResourceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Transactional
class DatabaseConstraintTests {
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private AppUsersService users;

    @ParameterizedTest
    @CsvSource({
            "PROPOSED, PROPOSED", "PROPOSED, APPROVED", "PROPOSED, CONFIRMED",
            "APPROVED, PROPOSED", "APPROVED, APPROVED", "APPROVED, CONFIRMED",
            "CONFIRMED, PROPOSED", "CONFIRMED, APPROVED", "CONFIRMED, CONFIRMED"
    })
    void rejectsEveryCombinationOfDuplicateActivePlanStatuses(PlanStatus existing, PlanStatus duplicate) {
        UUID requestId = createRequest();
        insertPlan(requestId, existing);

        assertThatThrownBy(() -> insertPlan(requestId, duplicate))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uq_allocation_plan_active_request");
    }

    @Test
    void allowsSupersededHistoryAlongsideActivePlansForDifferentRequests() {
        UUID requestId = createRequest();
        UUID secondRequestId = createRequest();
        insertPlan(requestId, PlanStatus.PROPOSED);
        insertPlan(requestId, PlanStatus.SUPERSEDED);
        insertPlan(requestId, PlanStatus.SUPERSEDED);
        insertPlan(secondRequestId, PlanStatus.APPROVED);

        assertThat(jdbc.queryForObject("select count(*) from allocation_plan where request_id = ?", Integer.class,
                requestId)).isEqualTo(3);

        jdbc.update("update allocation_plan set status = 'SUPERSEDED' where request_id = ?", requestId);
        insertPlan(requestId, PlanStatus.CONFIRMED);
        assertThat(jdbc.queryForObject("select count(*) from allocation_plan where request_id = ?", Integer.class,
                requestId)).isEqualTo(4);
    }

    @Test
    void databaseRejectsMixedCaseDuplicateEmailWrittenOutsideTheService() {
        String email = "Fixture-I-" + UUID.randomUUID() + "@example.test";
        insertUser(email);

        assertThatThrownBy(() -> insertUser(email.toLowerCase(Locale.ROOT)))
                .isInstanceOf(DuplicateKeyException.class)
                .hasMessageContaining("uq_app_user_email_case_insensitive");
    }

    @Test
    void serviceRecognizesLegacyMixedCaseEmail() {
        String email = "Fixture-I-" + UUID.randomUUID() + "@example.test";
        insertUser(email);

        assertThatThrownBy(() -> users.createUser(
                new CreateAppUserRequest("Worker", email, null, null, Role.OUTREACH_WORKER)))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("Email address is already registered");
    }

    @Test
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void upgradesExistingV5AccountsWithoutRequiringAPasswordChange() {
        String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
        var dataSource = java.util.Objects.requireNonNull(jdbc.getDataSource());
        var old = org.flywaydb.core.Flyway.configure().dataSource(dataSource)
                .schemas(schema).target("5").load();
        try {
            old.migrate();
            UUID id = UUID.randomUUID();
            jdbc.update("insert into " + schema + ".app_user (id, display_name, email, password_hash, role, created_at) "
                    + "values (?, ?, ?, ?, ?, now())", id, "Legacy fixture", "legacy@example.test", "legacy-hash", "COORDINATOR");

            org.flywaydb.core.Flyway.configure().dataSource(dataSource).schemas(schema).load().migrate();
            var row = jdbc.queryForMap("select password_hash, role, password_change_required, credential_version from "
                    + schema + ".app_user where id = ?", id);
            assertThat(row).containsEntry("password_hash", "legacy-hash").containsEntry("role", "COORDINATOR")
                    .containsEntry("password_change_required", false).containsEntry("credential_version", 0L);
        } finally {
            jdbc.execute("drop schema if exists " + schema + " cascade");
        }
    }

    private UUID createRequest() {
        UUID workerId = insertUser(UUID.randomUUID() + "@example.test");
        UUID requestId = UUID.randomUUID();
        jdbc.update("""
                insert into assistance_request
                    (id, worker_id, location, total_people, elderly_count, wheelchair_users, created_at)
                values (?, ?, 'Test hall', 1, 0, 0, now())
                """, requestId, workerId);
        return requestId;
    }

    private UUID insertUser(String email) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into app_user (id, display_name, email, role, created_at)
                values (?, 'Fixture worker', ?, 'OUTREACH_WORKER', now())
                """, id, email);
        return id;
    }

    private void insertPlan(UUID requestId, PlanStatus status) {
        OffsetDateTime confirmedAt = status == PlanStatus.CONFIRMED ? OffsetDateTime.now() : null;
        jdbc.update("""
                insert into allocation_plan (id, request_id, baseline_people, status, created_at, confirmed_at,
                    proposal_total_people, proposal_wheelchair_users)
                select ?, id, 0, ?, now(), ?, total_people, wheelchair_users
                from assistance_request where id = ?
                """, UUID.randomUUID(), status.name(), confirmedAt, requestId);
    }
}
