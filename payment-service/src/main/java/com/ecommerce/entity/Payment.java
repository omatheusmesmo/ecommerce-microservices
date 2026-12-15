package com.ecommerce.entity;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * The recorded decision for one order's payment. The order id is the primary key, which is
 * what makes processing idempotent: the SAGA re-sends {@code ProcessPayment} when a reply is
 * lost, and a second command for the same order finds this row instead of deciding again.
 */
@Entity
@Table(name = "payment")
public class Payment extends PanacheEntityBase {

    @Id
    @Column(name = "order_id")
    public Long orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    public PaymentStatus status;

    @Column(nullable = false, precision = 10, scale = 2)
    public BigDecimal amount;

    @Column(nullable = false, length = 3)
    public String currency;

    @Column(length = 255)
    public String declineReason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    public PaymentMethod method = PaymentMethod.PIX;

    @Column(length = 100)
    public String providerChargeId;

    /** The secret in the link of the card payment page; whoever holds it can pay this order. */
    @Column(length = 64)
    public String payToken;

    public int cardAttempts;

    @Column(columnDefinition = "TEXT")
    public String brCode;

    @Column(columnDefinition = "TEXT")
    public String qrCodeBase64;

    public LocalDateTime expiresAt;

    @Column(nullable = false, updatable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    public Payment() {}

    private Payment(Long orderId, PaymentStatus status, BigDecimal amount, String currency, String declineReason) {
        this.orderId = orderId;
        this.status = status;
        this.amount = amount;
        this.currency = currency;
        this.declineReason = declineReason;
    }

    public static Payment approved(long orderId, BigDecimal amount, String currency) {
        return new Payment(orderId, PaymentStatus.APPROVED, amount, currency, null);
    }

    public static Payment pending(
            long orderId,
            BigDecimal amount,
            String currency,
            String chargeId,
            String brCode,
            String qrCodeBase64,
            LocalDateTime expiresAt) {
        Payment payment = new Payment(orderId, PaymentStatus.PENDING, amount, currency, null);
        payment.providerChargeId = chargeId;
        payment.brCode = brCode;
        payment.qrCodeBase64 = qrCodeBase64;
        payment.expiresAt = expiresAt;
        return payment;
    }

    public static Payment awaitingCard(
            long orderId, BigDecimal amount, String currency, String payToken, LocalDateTime expiresAt) {
        Payment payment = new Payment(orderId, PaymentStatus.PENDING, amount, currency, null);
        payment.method = PaymentMethod.CARD;
        payment.payToken = payToken;
        payment.expiresAt = expiresAt;
        return payment;
    }

    public static Payment declined(long orderId, BigDecimal amount, String currency, String reason) {
        return new Payment(orderId, PaymentStatus.DECLINED, amount, currency, reason);
    }
}
