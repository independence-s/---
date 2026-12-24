-- Drop the unused ADMIN role allowance added in V4: there is no admin page or permission rule.
UPDATE accounts
SET role = CASE WHEN stall_id IS NULL THEN 'DINER' ELSE 'STAFF' END
WHERE CAST(role AS BINARY) = 'ADMIN';

ALTER TABLE accounts
    DROP CHECK chk_account_role_scope,
    ADD CONSTRAINT chk_account_role_scope CHECK (
        (CAST(role AS BINARY) = 'DINER' AND stall_id IS NULL)
        OR (CAST(role AS BINARY) = 'STAFF' AND stall_id IS NOT NULL)
    );
