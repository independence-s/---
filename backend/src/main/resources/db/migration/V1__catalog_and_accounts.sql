CREATE TABLE canteens (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(80) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE stalls (
    id BIGINT NOT NULL AUTO_INCREMENT,
    canteen_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    accepting_orders BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    CONSTRAINT fk_stall_canteen FOREIGN KEY (canteen_id) REFERENCES canteens (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE dishes (
    id BIGINT NOT NULL AUTO_INCREMENT,
    stall_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    price DECIMAL(10, 2) NOT NULL,
    sale_status VARCHAR(15) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_dish_stall FOREIGN KEY (stall_id) REFERENCES stalls (id),
    CONSTRAINT chk_dish_price CHECK (price >= 0),
    CONSTRAINT chk_dish_sale_status CHECK (sale_status IN ('AVAILABLE', 'SOLD_OUT', 'OFF_SHELF'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE accounts (
    id BIGINT NOT NULL AUTO_INCREMENT,
    username VARCHAR(64) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(12) NOT NULL,
    stall_id BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uq_account_username UNIQUE (username),
    CONSTRAINT fk_account_stall FOREIGN KEY (stall_id) REFERENCES stalls (id),
    CONSTRAINT chk_account_role_stall CHECK (
        (role = 'DINER' AND stall_id IS NULL)
        OR (role = 'STAFF' AND stall_id IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
