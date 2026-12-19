-- Existing proposed acceptances are conditional. No stock was committed until APPROVED.
ALTER TABLE allocation_plan ADD COLUMN capacity_protected BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE allocation_plan SET capacity_protected = TRUE WHERE status IN ('APPROVED', 'CONFIRMED');
ALTER TABLE allocation_plan ADD CONSTRAINT ck_protected_plan_active
    CHECK (NOT capacity_protected OR status <> 'SUPERSEDED');

ALTER TABLE shelter_inventory
    ADD COLUMN protected_beds INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN protected_blankets INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN protected_surplus INTEGER NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_plan_capacity CHECK (
        protected_beds >= 0 AND protected_blankets BETWEEN 0 AND protected_beds AND protected_surplus >= 0
        AND reserved_beds::bigint + pending_beds + protected_beds <= beds
        AND reserved_beds::bigint + protected_blankets + outgoing_held + protected_surplus <= blankets
        AND (protected_surplus = 0 OR beds::bigint + outgoing_held + protected_surplus <= blankets)
    );
