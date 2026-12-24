ALTER TABLE dishes
    ADD COLUMN stock INT,
    ADD CONSTRAINT chk_dish_stock CHECK (stock >= 0);

ALTER TABLE order_items
    ADD COLUMN stock_reserved BOOLEAN NOT NULL DEFAULT FALSE;
