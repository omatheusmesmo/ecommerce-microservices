package com.ecommerce.gateway;

import java.time.LocalDateTime;

/**
 * What a gateway answered to a charge. A Pix is created pending and settles later, so a gateway
 * that has only the QR code to show answers {@link Pending}; one that decides on the spot answers
 * {@link Approved} or {@link Declined}.
 */
public sealed interface ChargeResult {

    record Approved() implements ChargeResult {}

    record Declined(String reason) implements ChargeResult {}

    /** A card cannot be charged until the customer enters it on the payment page. */
    record AwaitingCard() implements ChargeResult {}

    record Pending(String chargeId, String brCode, String qrCodeBase64, LocalDateTime expiresAt)
            implements ChargeResult {}
}
