CREATE TABLE payment (
    order_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    amount DECIMAL(10,2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    decline_reason VARCHAR(255),
    created_at TIMESTAMP NOT NULL DEFAULT now(),

    CONSTRAINT pk_payment PRIMARY KEY (order_id),
    CONSTRAINT chk_payment_status CHECK (status IN ('APPROVED', 'DECLINED'))
);
