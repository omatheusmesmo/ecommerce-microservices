ALTER TABLE orders ADD COLUMN owner_subject VARCHAR(64);

CREATE INDEX idx_orders_owner_subject ON orders (owner_subject);
