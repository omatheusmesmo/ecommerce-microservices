ALTER TABLE orders ADD COLUMN payment_method VARCHAR(10) NOT NULL DEFAULT 'PIX';
ALTER TABLE orders ADD CONSTRAINT chk_orders_payment_method CHECK (payment_method IN ('PIX', 'CARD'));
ALTER TABLE orders ADD COLUMN payment_url TEXT;
