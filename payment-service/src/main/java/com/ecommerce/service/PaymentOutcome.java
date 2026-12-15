package com.ecommerce.service;

import java.math.BigDecimal;

/**
 * What the payment decision came to. Exactly one of two cases, so a declined payment carries
 * its reason and an approved one carries what was charged, with no field that is meaningless
 * in the other case.
 */
public sealed interface PaymentOutcome {

    long orderId();

    record Approved(long orderId, BigDecimal amount, String currency) implements PaymentOutcome {}

    record Declined(long orderId, String reason) implements PaymentOutcome {}
}
