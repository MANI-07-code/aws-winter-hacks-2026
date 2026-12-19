ALTER TABLE app_user
    DROP CONSTRAINT ck_app_user_role,
    ADD CONSTRAINT ck_app_user_role CHECK (role IN ('OUTREACH_WORKER', 'COORDINATOR', 'ADMIN')),
    ADD COLUMN password_change_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN credential_version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_app_user_credential_version CHECK (credential_version >= 0),
    ADD CONSTRAINT ck_app_user_required_password CHECK (NOT password_change_required OR password_hash IS NOT NULL);
