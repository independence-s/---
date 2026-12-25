ALTER TABLE accounts
    DROP CHECK chk_account_role_scope,
    ADD COLUMN enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_account_role_scope CHECK (
        (CAST(role AS BINARY) IN ('DINER', 'ADMIN') AND stall_id IS NULL)
        OR (CAST(role AS BINARY) = 'STAFF' AND stall_id IS NOT NULL)
    );
