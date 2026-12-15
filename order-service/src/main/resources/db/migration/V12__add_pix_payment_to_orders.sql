ALTER TABLE orders ADD COLUMN payment_charge_id VARCHAR(100);
ALTER TABLE orders ADD COLUMN payment_br_code TEXT;
ALTER TABLE orders ADD COLUMN payment_qr_code_base64 TEXT;
ALTER TABLE orders ADD COLUMN payment_expires_at TIMESTAMP;
