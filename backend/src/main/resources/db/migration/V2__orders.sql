CREATE TABLE meal_orders (
    id BIGINT NOT NULL AUTO_INCREMENT,
    diner_id BIGINT NOT NULL,
    stall_id BIGINT NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) NOT NULL,
    total DECIMAL(24, 2) NOT NULL,
    reason VARCHAR(240),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uq_order_request UNIQUE (diner_id, request_id),
    INDEX ix_diner_orders (diner_id, id),
    INDEX ix_stall_orders (stall_id, id),
    CONSTRAINT fk_order_diner FOREIGN KEY (diner_id) REFERENCES accounts (id),
    CONSTRAINT fk_order_stall FOREIGN KEY (stall_id) REFERENCES stalls (id),
    CONSTRAINT chk_order_total CHECK (total >= 0),
    CONSTRAINT chk_order_status CHECK (status IN ('PENDING', 'PREPARING', 'CANCELLED', 'REJECTED')),
    CONSTRAINT chk_order_reason CHECK (
        (status = 'REJECTED' AND reason IS NOT NULL) OR (status <> 'REJECTED' AND reason IS NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE order_items (
    order_id BIGINT NOT NULL,
    dish_id BIGINT NOT NULL,
    dish_name VARCHAR(80) NOT NULL,
    unit_price DECIMAL(10, 2) NOT NULL,
    quantity INT NOT NULL,
    PRIMARY KEY (order_id, dish_id),
    CONSTRAINT fk_item_order FOREIGN KEY (order_id) REFERENCES meal_orders (id),
    CONSTRAINT fk_item_dish FOREIGN KEY (dish_id) REFERENCES dishes (id),
    CONSTRAINT chk_item_price CHECK (unit_price >= 0),
    CONSTRAINT chk_item_quantity CHECK (quantity > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE order_state_events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    previous_status VARCHAR(16),
    new_status VARCHAR(16) NOT NULL,
    reason VARCHAR(240),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT fk_event_order FOREIGN KEY (order_id) REFERENCES meal_orders (id),
    CONSTRAINT fk_event_actor FOREIGN KEY (actor_id) REFERENCES accounts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
