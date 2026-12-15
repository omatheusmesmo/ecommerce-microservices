package com.ecommerce.service;

import com.ecommerce.entity.Payment;

/** Turns a recorded payment into the outcome announced to the order SAGA. */
final class PaymentOutcomes {

    private PaymentOutcomes() {}

    static PaymentOutcome of(Payment payment) {
        return switch (payment.status) {
            case PENDING ->
                new PaymentOutcome.Pending(
                        payment.orderId,
                        payment.method,
                        payment.providerChargeId,
                        payment.brCode,
                        payment.qrCodeBase64,
                        payment.payToken,
                        payment.expiresAt);
            case APPROVED -> new PaymentOutcome.Approved(payment.orderId, payment.amount, payment.currency);
            case DECLINED -> new PaymentOutcome.Declined(payment.orderId, payment.declineReason);
        };
    }
}
