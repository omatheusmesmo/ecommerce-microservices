package com.ecommerce.service;

import com.ecommerce.entity.PaymentMethod;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * What the payment decision came to. One of three cases, so a declined payment carries
 * its reason and an approved one carries what was charged, with no field that is meaningless
 * in the other case.
 */
public sealed interface PaymentOutcome {

    long orderId();

    record Pending(
            long orderId,
            PaymentMethod method,
            String chargeId,
            String brCode,
            String qrCodeBase64,
            String payToken,
            LocalDateTime expiresAt)
            implements PaymentOutcome {}

    record Approved(long orderId, BigDecimal amount, String currency) implements PaymentOutcome {}

    record Declined(long orderId, String reason) implements PaymentOutcome {}
}
