alter table allocation_plan
    add column proposal_total_people integer,
    add column proposal_wheelchair_users integer,
    add column proposal_demand_estimated boolean not null default false;

-- Old plans did not record demand. Use the current request and the saved plan
-- quantities as lower bounds, and distinguish these estimates from new snapshots.
with placements as (
    select plan_id, sum(people) as people, sum(wheelchair_users) as wheelchair_users
    from allocation
    group by plan_id
), demand as (
    select plan.id,
        greatest(request.total_people, plan.baseline_people, placements.people, placements.wheelchair_users) as people,
        greatest(request.wheelchair_users, placements.wheelchair_users) as wheelchair_users
    from allocation_plan as plan
    join assistance_request as request on request.id = plan.request_id
    left join placements on placements.plan_id = plan.id
)
update allocation_plan as plan
set proposal_total_people = demand.people,
    proposal_wheelchair_users = demand.wheelchair_users,
    proposal_demand_estimated = true
from demand
where plan.id = demand.id;

alter table allocation_plan
    alter column proposal_total_people set not null,
    alter column proposal_wheelchair_users set not null,
    add constraint allocation_plan_proposal_demand_check
        check (proposal_total_people > 0
            and proposal_total_people >= baseline_people
            and proposal_wheelchair_users between 0 and proposal_total_people);
