-- Normalize any role values previously accepted by the database's case-insensitive collation.
UPDATE accounts
SET role = CASE WHEN stall_id IS NULL THEN 'DINER' ELSE 'STAFF' END
WHERE CAST(role AS BINARY) NOT IN ('DINER', 'STAFF');

ALTER TABLE accounts
    DROP CHECK chk_account_role_stall,
    ADD CONSTRAINT chk_account_role_scope CHECK (
        (CAST(role AS BINARY) IN ('DINER', 'ADMIN') AND stall_id IS NULL)
        OR (CAST(role AS BINARY) = 'STAFF' AND stall_id IS NOT NULL)
    );
