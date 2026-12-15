package com.ecommerce.dto;

import com.ecommerce.entity.Order;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDateTime;

/**
 * What an order waits to be paid with. A Pix carries the copy-and-paste code and the QR code image,
 * a card carries the link of the page where it is entered. The link is a credential, so this is
 * shown only to the owner of the order, which every order read already enforces.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PendingPaymentResponse(
        String method, String brCode, String qrCodeBase64, String paymentUrl, LocalDateTime expiresAt) {

    public static PendingPaymentResponse from(Order order) {
        if (order.paymentExpiresAt == null) {
            return null;
        }
        return new PendingPaymentResponse(
                order.paymentMethod.name(),
                order.paymentBrCode,
                order.paymentQrCodeBase64,
                order.paymentUrl,
                order.paymentExpiresAt);
    }
}
