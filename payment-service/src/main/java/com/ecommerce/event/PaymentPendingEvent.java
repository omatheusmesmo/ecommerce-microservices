package com.ecommerce.event;

import io.quarkus.runtime.annotations.RegisterForReflection;
import java.time.LocalDateTime;

/** A charge was created and waits for the customer: the Pix to pay and the moment it stops being valid. */
@RegisterForReflection
public record PaymentPendingEvent(
        long orderId, String chargeId, String brCode, String qrCodeBase64, LocalDateTime expiresAt) {}
