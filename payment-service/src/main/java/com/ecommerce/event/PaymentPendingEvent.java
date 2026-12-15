package com.ecommerce.event;

import io.quarkus.runtime.annotations.RegisterForReflection;
import java.time.LocalDateTime;

/**
 * A payment was started and waits for the customer. A Pix carries its code and QR code, a card
 * carries the link of the payment page where it is entered.
 */
@RegisterForReflection
public record PaymentPendingEvent(
        long orderId,
        String method,
        String chargeId,
        String brCode,
        String qrCodeBase64,
        String paymentUrl,
        LocalDateTime expiresAt) {}
