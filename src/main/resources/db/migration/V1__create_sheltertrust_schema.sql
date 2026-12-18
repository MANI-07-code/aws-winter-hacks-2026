CREATE TABLE app_user (
    id UUID PRIMARY KEY,
    display_name VARCHAR(255) NOT NULL,
    email VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255),
    phone_number VARCHAR(16),
    role VARCHAR(24) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_app_user_email UNIQUE (email),
    CONSTRAINT ck_app_user_role CHECK (role IN ('OUTREACH_WORKER', 'COORDINATOR'))
);

CREATE TABLE shelter (
    id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    location VARCHAR(255) NOT NULL,
    has_water BOOLEAN NOT NULL,
    has_toilets BOOLEAN NOT NULL,
    wheelchair_accessible BOOLEAN NOT NULL,
    coordinator_id UUID NOT NULL REFERENCES app_user (id),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_shelter_coordinator UNIQUE (coordinator_id)
);

CREATE TABLE shelter_inventory (
    shelter_id UUID PRIMARY KEY REFERENCES shelter (id),
    beds INTEGER NOT NULL CHECK (beds >= 0),
    blankets INTEGER NOT NULL CHECK (blankets >= 0),
    reserved_beds INTEGER NOT NULL DEFAULT 0 CHECK (reserved_beds >= 0),
    outgoing_held INTEGER NOT NULL DEFAULT 0 CHECK (outgoing_held >= 0),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_shelter_inventory_bed_reservations CHECK (reserved_beds <= beds),
    CONSTRAINT ck_shelter_inventory_blanket_stock
        CHECK (CAST(reserved_beds AS BIGINT) + outgoing_held <= blankets)
);

CREATE TABLE assistance_request (
    id UUID PRIMARY KEY,
    worker_id UUID NOT NULL REFERENCES app_user (id),
    location TEXT NOT NULL,
    total_people INTEGER NOT NULL CHECK (total_people > 0),
    elderly_count INTEGER NOT NULL CHECK (elderly_count >= 0),
    wheelchair_users INTEGER NOT NULL CHECK (wheelchair_users >= 0),
    available_vehicles INTEGER CHECK (available_vehicles >= 0),
    additional_notes TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_assistance_request_elderly_count CHECK (elderly_count <= total_people),
    CONSTRAINT ck_assistance_request_wheelchair_users CHECK (wheelchair_users <= total_people)
);

CREATE TABLE allocation_plan (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL REFERENCES assistance_request (id),
    baseline_people INTEGER NOT NULL CHECK (baseline_people >= 0),
    status VARCHAR(20) NOT NULL DEFAULT 'PROPOSED',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    confirmed_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_allocation_plan_status
        CHECK (status IN ('PROPOSED', 'SUPERSEDED', 'CONFIRMED', 'APPROVED')),
    CONSTRAINT ck_allocation_plan_confirmation
        CHECK ((status = 'CONFIRMED') = (confirmed_at IS NOT NULL))
);

CREATE TABLE allocation (
    id UUID PRIMARY KEY,
    plan_id UUID NOT NULL REFERENCES allocation_plan (id),
    shelter_id UUID NOT NULL REFERENCES shelter (id),
    people INTEGER NOT NULL CHECK (people > 0),
    wheelchair_users INTEGER NOT NULL CHECK (wheelchair_users >= 0),
    distance_km NUMERIC(9, 2) NOT NULL CHECK (distance_km >= 0),
    approved_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_allocation_plan_shelter UNIQUE (plan_id, shelter_id),
    CONSTRAINT ck_allocation_wheelchair_users CHECK (wheelchair_users <= people)
);

CREATE TABLE resource_transfer (
    id UUID PRIMARY KEY,
    plan_id UUID NOT NULL REFERENCES allocation_plan (id),
    donor_id UUID NOT NULL REFERENCES shelter (id),
    recipient_id UUID NOT NULL REFERENCES shelter (id),
    blankets INTEGER NOT NULL CHECK (blankets > 0),
    status VARCHAR(20) NOT NULL DEFAULT 'PROPOSED',
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_resource_transfer_plan_route UNIQUE (plan_id, donor_id, recipient_id),
    CONSTRAINT ck_resource_transfer_distinct_shelters CHECK (donor_id <> recipient_id),
    CONSTRAINT ck_resource_transfer_status
        CHECK (status IN ('PROPOSED', 'INITIATED', 'IN_TRANSIT', 'DELIVERED', 'REJECTED'))
);

CREATE INDEX ix_assistance_request_worker ON assistance_request (worker_id);
CREATE INDEX ix_allocation_plan_request ON allocation_plan (request_id);
CREATE INDEX ix_allocation_shelter ON allocation (shelter_id);
CREATE INDEX ix_resource_transfer_donor ON resource_transfer (donor_id);
CREATE INDEX ix_resource_transfer_recipient ON resource_transfer (recipient_id);
