ALTER TABLE meal_orders
    ADD COLUMN payment_method VARCHAR(12) NOT NULL DEFAULT 'ON_SITE',
    ADD CONSTRAINT chk_order_payment_method CHECK (payment_method IN ('ON_SITE', 'SIMULATED'));
