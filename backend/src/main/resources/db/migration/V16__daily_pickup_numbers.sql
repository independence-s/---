CREATE TABLE stall_pickup_sequences (
    stall_id BIGINT NOT NULL,
    biz_date DATE NOT NULL,
    last_number INT NOT NULL,
    PRIMARY KEY (stall_id, biz_date),
    CONSTRAINT fk_pickup_sequence_stall FOREIGN KEY (stall_id) REFERENCES stalls (id),
    CONSTRAINT chk_pickup_sequence_positive CHECK (last_number > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE meal_orders
    DROP CHECK chk_order_pickup,
    ADD COLUMN pickup_biz_date DATE,
    ADD COLUMN pickup_number INT,
    ADD CONSTRAINT uq_stall_daily_pickup_number UNIQUE (stall_id, pickup_biz_date, pickup_number),
    ADD CONSTRAINT chk_order_pickup CHECK (
        (pickup_biz_date IS NOT NULL AND pickup_number IS NOT NULL AND pickup_number > 0 AND pickup_code IS NULL)
        OR (pickup_biz_date IS NULL AND pickup_number IS NULL AND (
            (status = 'READY' AND pickup_code IS NOT NULL)
            OR (status <> 'READY' AND pickup_code IS NULL)
        ))
    );
