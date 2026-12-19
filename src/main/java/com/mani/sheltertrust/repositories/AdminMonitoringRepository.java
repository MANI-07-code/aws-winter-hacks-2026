package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.dto.response.AdminMonitoring.*;
import com.mani.sheltertrust.enums.PlanStatus;
import com.mani.sheltertrust.enums.Role;
import com.mani.sheltertrust.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class AdminMonitoringRepository {
    private static final int PAGE_SIZE = 25;
    private static final String COMMITTED = "p.status in ('APPROVED', 'CONFIRMED') or (p.capacity_protected and a.approved_at is not null)";
    private static final String ACTIVE_TRANSFERS = """
            t.status in ('PROPOSED', 'INITIATED', 'IN_TRANSIT') and p.status in ('PROPOSED', 'APPROVED')
            """;
    private static final String REQUEST_STATUS = "coalesce(p.status, 'AWAITING_PLAN')";
    private static final String USERS = """
            select u.id, u.display_name, u.email, u.phone_number, u.role, u.created_at,
                s.id as shelter_id, s.name as shelter_name
            from app_user u left join shelter s on s.coordinator_id = u.id
            """;
    private static final String SHELTERS = """
            select s.id, s.name, s.location, s.latitude, s.longitude, s.has_water, s.has_toilets,
                s.wheelchair_accessible, s.coordinator_id, u.display_name as coordinator_name, s.updated_at,
                i.beds, i.blankets, i.reserved_beds, i.pending_beds, i.outgoing_held,
                i.protected_beds, i.protected_blankets, i.protected_surplus, i.updated_at as inventory_updated_at
            from shelter s join app_user u on u.id = s.coordinator_id
            left join shelter_inventory i on i.shelter_id = s.id
            """;
    private static final String REQUESTS = """
            select r.id, r.worker_id, u.display_name as requester_name, r.location, r.latitude, r.longitude,
                r.total_people, r.elderly_count, r.wheelchair_users, r.available_vehicles, r.created_at, %s as status
            from assistance_request r join app_user u on u.id = r.worker_id
            left join allocation_plan p on p.request_id = r.id and p.status in ('PROPOSED', 'APPROVED', 'CONFIRMED')
            """.formatted(REQUEST_STATUS);
    private static final String PLANS = """
            select p.id, p.request_id, p.status, p.baseline_people, p.proposal_total_people,
                p.proposal_wheelchair_users, p.proposal_demand_estimated, p.created_at, p.confirmed_at
            from allocation_plan p
            """;
    private static final String ACCOMMODATIONS = """
            select a.id, a.plan_id, p.request_id, a.shelter_id, s.name as shelter_name,
                u.display_name as requester_name, a.people, a.wheelchair_users, p.status as plan_status,
                a.approved_at, p.created_at,
                case when %1$s then a.people - a.pending_beds else 0 end as backed_beds,
                case when %1$s then a.pending_beds else 0 end as pending_beds
            from allocation a join shelter s on s.id = a.shelter_id
            join allocation_plan p on p.id = a.plan_id
            join assistance_request r on r.id = p.request_id
            join app_user u on u.id = r.worker_id
            """.formatted(COMMITTED);
    private static final String TRANSFERS = """
            select t.id, t.plan_id, p.request_id, t.donor_id, donor.name as donor_name,
                t.recipient_id, recipient.name as recipient_name, t.blankets, t.status, p.status as plan_status,
                t.donor_accepted_at is not null as transportation_confirmed,
                t.donor_accepted_at, t.recipient_accepted_at, t.dispatched_at, t.delivered_at, t.updated_at
            from resource_transfer t join allocation_plan p on p.id = t.plan_id
            join shelter donor on donor.id = t.donor_id
            join shelter recipient on recipient.id = t.recipient_id
            """;

    private final JdbcClient jdbc;

    public AdminMonitoringRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Summary summary() {
        return jdbc.sql("""
                select (select count(*) from shelter) as registered_shelters,
                    (select count(*) from app_user where role = 'OUTREACH_WORKER') as outreach_workers,
                    (select count(*) from app_user where role = 'COORDINATOR') as coordinators,
                    (select count(*) from assistance_request) as assistance_requests,
                    cast(null as bigint) as occupied_beds,
                    inventory.reserved_beds, inventory.pending_beds,
                    transfers.total_transfers, transfers.completed_transfers, transfers.active_transfers
                from (select coalesce(sum(reserved_beds), 0) as reserved_beds,
                             coalesce(sum(pending_beds), 0) as pending_beds from shelter_inventory) inventory
                cross join (select count(*) as total_transfers,
                                   count(*) filter (where t.status = 'DELIVERED') as completed_transfers,
                                   count(*) filter (where %s) as active_transfers
                            from resource_transfer t join allocation_plan p on p.id = t.plan_id) transfers
                """.formatted(ACTIVE_TRANSFERS)).query(Summary.class).single();
    }

    public Page<UserRow> users(Role role, String search, int page) {
        var query = new Filters();
        query.equal("u.role", "role", role == null ? null : role.name());
        query.search("u.display_name || ' ' || u.email", search);
        return page(USERS, "lower(u.display_name), u.id", query, page, UserRow.class);
    }

    public UserRow user(UUID id) {
        return detail(USERS, "u.id", id, UserRow.class);
    }

    public Page<ShelterRow> shelters(String search, int page) {
        var query = new Filters();
        query.search("s.name || ' ' || s.location", search);
        return page(SHELTERS, "lower(s.name), s.id", query, page, ShelterRow.class);
    }

    public ShelterRow shelter(UUID id) {
        return detail(SHELTERS, "s.id", id, ShelterRow.class);
    }

    public Page<RequestRow> requests(UUID workerId, RequestStatus status, int page) {
        var query = new Filters();
        query.equal("r.worker_id", "workerId", workerId);
        query.equal(REQUEST_STATUS, "status", status == null ? null : status.name());
        return page(REQUESTS, "r.created_at desc, r.id", query, page, RequestRow.class);
    }

    public RequestRow request(UUID id) {
        return detail(REQUESTS, "r.id", id, RequestRow.class);
    }

    public Page<PlanRow> plans(UUID requestId, int page) {
        var query = new Filters();
        query.equal("p.request_id", "requestId", requestId);
        return page(PLANS, "p.created_at desc, p.id", query, page, PlanRow.class);
    }

    public Page<AccommodationRow> accommodations(UUID shelterId, UUID planId, PlanStatus status, int page) {
        var query = new Filters();
        query.equal("a.shelter_id", "shelterId", shelterId);
        query.equal("a.plan_id", "planId", planId);
        query.equal("p.status", "status", status == null ? null : status.name());
        return page(ACCOMMODATIONS, "p.created_at desc, a.id", query, page, AccommodationRow.class);
    }

    public AccommodationRow accommodation(UUID id) {
        return detail(ACCOMMODATIONS, "a.id", id, AccommodationRow.class);
    }

    public Page<TransferRow> transfers(UUID shelterId, UUID planId, Direction direction, TransferFilter filter, int page) {
        var query = new Filters();
        if (shelterId != null) {
            String condition = switch (direction == null ? "" : direction.name()) {
                case "INCOMING" -> "t.recipient_id = :shelterId";
                case "OUTGOING" -> "t.donor_id = :shelterId";
                default -> "(t.recipient_id = :shelterId or t.donor_id = :shelterId)";
            };
            query.add(condition, "shelterId", shelterId);
        }
        query.equal("t.plan_id", "planId", planId);
        if (filter != null) {
            switch (filter) {
                case ACTIVE -> query.conditions.add(ACTIVE_TRANSFERS);
                case SUPERSEDED -> query.conditions.add("t.status = 'PROPOSED' and p.status = 'SUPERSEDED'");
                case PROPOSED -> query.conditions.add("t.status = 'PROPOSED' and p.status = 'PROPOSED'");
                default -> query.equal("t.status", "status", filter.name());
            }
        }
        return page(TRANSFERS, "t.updated_at desc, t.id", query, page, TransferRow.class);
    }

    public TransferRow transfer(UUID id) {
        return detail(TRANSFERS, "t.id", id, TransferRow.class);
    }

    private <T> Page<T> page(String sql, String order, Filters filters, int page, Class<T> type) {
        filters.parameters.put("limit", PAGE_SIZE + 1);
        filters.parameters.put("offset", page * PAGE_SIZE);
        List<T> rows = jdbc.sql(sql + filters.where() + " order by " + order + " limit :limit offset :offset")
                .params(filters.parameters).query(type).list();
        boolean hasNext = rows.size() > PAGE_SIZE;
        return new Page<>(hasNext ? List.copyOf(rows.subList(0, PAGE_SIZE)) : rows, page, hasNext);
    }

    private <T> T detail(String sql, String idColumn, UUID id, Class<T> type) {
        return jdbc.sql(sql + " where " + idColumn + " = :id").param("id", id).query(type).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Administrative record not found"));
    }

    private static final class Filters {
        final List<String> conditions = new ArrayList<>();
        final Map<String, Object> parameters = new HashMap<>();

        void add(String condition, String key, Object value) {
            conditions.add(condition);
            parameters.put(key, value);
        }

        void equal(String column, String key, Object value) {
            if (value != null) {
                add(column + " = :" + key, key, value);
            }
        }

        void search(String field, String value) {
            if (value != null && !value.isBlank()) {
                add("strpos(lower(" + field + "), lower(:search)) > 0", "search", value.strip());
            }
        }

        String where() {
            return conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
        }
    }
}
