ALTER TABLE meal_orders
    DROP CHECK chk_order_status,
    DROP CHECK chk_order_reason,
    ADD COLUMN pickup_code CHAR(6) NULL AFTER reason,
    ADD COLUMN delivered_at TIMESTAMP(6) NULL AFTER pickup_code;

ALTER TABLE meal_orders
    ADD CONSTRAINT chk_order_status CHECK (
        status IN ('PENDING', 'PREPARING', 'READY', 'COMPLETED', 'CANCELLED', 'REJECTED', 'VOIDED', 'NO_SHOW')
    ),
    ADD CONSTRAINT chk_order_reason CHECK (
        (status IN ('REJECTED', 'VOIDED') AND reason IS NOT NULL)
        OR (status NOT IN ('REJECTED', 'VOIDED') AND reason IS NULL)
    ),
    ADD CONSTRAINT chk_order_pickup CHECK (
        (status = 'READY' AND pickup_code IS NOT NULL)
        OR (status <> 'READY' AND pickup_code IS NULL)
    ),
    ADD CONSTRAINT chk_order_delivered CHECK (
        (status = 'COMPLETED' AND delivered_at IS NOT NULL)
        OR (status <> 'COMPLETED' AND delivered_at IS NULL)
    ),
    ADD UNIQUE KEY uq_stall_pickup_code (stall_id, pickup_code);
