CREATE UNIQUE INDEX uq_allocation_plan_active_request
    ON allocation_plan (request_id)
    WHERE status IN ('PROPOSED', 'APPROVED', 'CONFIRMED');

CREATE UNIQUE INDEX uq_app_user_email_case_insensitive
    ON app_user (LOWER(email COLLATE "C"));
