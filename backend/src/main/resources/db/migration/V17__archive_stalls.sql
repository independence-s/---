ALTER TABLE stalls
    ADD COLUMN archived_at TIMESTAMP(6) NULL,
    ADD CONSTRAINT chk_stall_archived_closed CHECK (archived_at IS NULL OR accepting_orders = FALSE);
