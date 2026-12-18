alter table shelter
    add column latitude double precision,
    add column longitude double precision,
    add constraint shelter_coordinate_pair check (
        (latitude is null and longitude is null)
        or (latitude is not null and longitude is not null
            and latitude between -90 and 90 and longitude between -180 and 180));

alter table assistance_request
    add column latitude double precision,
    add column longitude double precision,
    add constraint assistance_request_coordinate_pair check (
        (latitude is null and longitude is null)
        or (latitude is not null and longitude is not null
            and latitude between -90 and 90 and longitude between -180 and 180));

-- Earlier plans used only simulated distances and did not capture their routing inputs.
alter table allocation_plan
    add column distance_source varchar(20) not null default 'SIMULATED',
    add column routing_inputs jsonb,
    add constraint allocation_plan_distance_source check (distance_source in ('SIMULATED', 'AWS_ROAD'));

-- Store simulated numbers as before. AWS road distances are used during proposal generation only.
alter table allocation alter column distance_km drop not null;
