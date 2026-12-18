ALTER TABLE shelter_inventory
    ADD COLUMN pending_beds INTEGER NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_shelter_inventory_pending_beds
        CHECK (pending_beds >= 0 AND CAST(reserved_beds AS BIGINT) + pending_beds <= beds);

ALTER TABLE allocation
    ADD COLUMN pending_beds INTEGER NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_allocation_pending_beds CHECK (pending_beds BETWEEN 0 AND people);

ALTER TABLE resource_transfer
    ADD COLUMN donor_accepted_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN recipient_accepted_at TIMESTAMP WITH TIME ZONE;
