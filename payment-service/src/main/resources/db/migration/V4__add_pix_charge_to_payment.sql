ALTER TABLE payment DROP CONSTRAINT chk_payment_status;
ALTER TABLE payment ADD CONSTRAINT chk_payment_status CHECK (status IN ('PENDING', 'APPROVED', 'DECLINED'));

ALTER TABLE payment ADD COLUMN provider_charge_id VARCHAR(100);
ALTER TABLE payment ADD COLUMN br_code TEXT;
ALTER TABLE payment ADD COLUMN qr_code_base64 TEXT;
ALTER TABLE payment ADD COLUMN expires_at TIMESTAMP;

CREATE UNIQUE INDEX uk_payment_provider_charge_id ON payment (provider_charge_id) WHERE provider_charge_id IS NOT NULL;
CREATE INDEX idx_payment_pending_expiry ON payment (expires_at) WHERE status = 'PENDING';
