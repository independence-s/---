CREATE TABLE dish_wishes (
    id BIGINT NOT NULL AUTO_INCREMENT,
    diner_id BIGINT NOT NULL,
    stall_id BIGINT NOT NULL,
    dish_name VARCHAR(80) NOT NULL,
    note VARCHAR(240),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    INDEX ix_wish_diner (diner_id, id),
    INDEX ix_wish_stall (stall_id, id),
    CONSTRAINT fk_wish_diner FOREIGN KEY (diner_id) REFERENCES accounts (id),
    CONSTRAINT fk_wish_stall FOREIGN KEY (stall_id) REFERENCES stalls (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
