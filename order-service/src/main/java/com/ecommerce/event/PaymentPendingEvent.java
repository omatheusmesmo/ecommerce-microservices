package com.ecommerce.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.time.LocalDateTime;

/** The payment-service started a payment that waits for the customer: a Pix to pay or a card page to open. */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentPendingEvent(
        long orderId,
        String method,
        String chargeId,
        String brCode,
        String qrCodeBase64,
        String paymentUrl,
        LocalDateTime expiresAt) {}
