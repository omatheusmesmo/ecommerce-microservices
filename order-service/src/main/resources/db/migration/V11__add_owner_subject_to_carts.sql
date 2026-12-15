ALTER TABLE carts ADD COLUMN owner_subject VARCHAR(64);

CREATE INDEX idx_carts_owner_subject ON carts (owner_subject);
