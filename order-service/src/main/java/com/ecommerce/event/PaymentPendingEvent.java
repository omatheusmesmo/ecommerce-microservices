package com.ecommerce.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.time.LocalDateTime;

/** The payment-service created a Pix that waits for the customer. */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentPendingEvent(
        long orderId, String chargeId, String brCode, String qrCodeBase64, LocalDateTime expiresAt) {}
