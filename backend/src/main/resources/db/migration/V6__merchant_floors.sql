ALTER TABLE stalls
    ADD COLUMN floor_number SMALLINT NOT NULL DEFAULT 1,
    ADD CONSTRAINT chk_merchant_floor CHECK (floor_number > 0);
