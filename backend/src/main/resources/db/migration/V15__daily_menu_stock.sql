ALTER TABLE dishes
    ADD COLUMN default_stock INT,
    ADD CONSTRAINT chk_dish_default_stock CHECK (default_stock >= 0);

UPDATE dishes SET default_stock = stock;

CREATE TABLE daily_menu_stock (
    id BIGINT NOT NULL AUTO_INCREMENT,
    dish_id BIGINT NOT NULL,
    biz_date DATE NOT NULL,
    sale_price DECIMAL(10, 2) NOT NULL,
    planned_stock INT,
    remaining_stock INT,
    PRIMARY KEY (id),
    CONSTRAINT uq_daily_dish_date UNIQUE (dish_id, biz_date),
    CONSTRAINT fk_daily_stock_dish FOREIGN KEY (dish_id) REFERENCES dishes (id),
    CONSTRAINT chk_daily_sale_price CHECK (sale_price >= 0),
    CONSTRAINT chk_daily_stock_bounds CHECK (
        (planned_stock IS NULL AND remaining_stock IS NULL)
        OR (planned_stock IS NOT NULL AND remaining_stock IS NOT NULL
            AND remaining_stock BETWEEN 0 AND planned_stock)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE order_items
    ADD COLUMN daily_stock_id BIGINT,
    ADD CONSTRAINT fk_item_daily_stock FOREIGN KEY (daily_stock_id) REFERENCES daily_menu_stock (id);
