ALTER TABLE payment ADD COLUMN method VARCHAR(10) NOT NULL DEFAULT 'PIX';
ALTER TABLE payment ADD CONSTRAINT chk_payment_method CHECK (method IN ('PIX', 'CARD'));
ALTER TABLE payment ADD COLUMN pay_token VARCHAR(64);
ALTER TABLE payment ADD COLUMN card_attempts INT NOT NULL DEFAULT 0;

CREATE UNIQUE INDEX uk_payment_pay_token ON payment (pay_token) WHERE pay_token IS NOT NULL;
