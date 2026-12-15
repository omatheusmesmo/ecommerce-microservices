package com.ecommerce.dto;

import com.ecommerce.entity.Order;
import java.time.LocalDateTime;

/** The Pix an order waits to be paid with: the copy-and-paste code, the QR code image and when it stops working. */
public record PixPaymentResponse(String brCode, String qrCodeBase64, LocalDateTime expiresAt) {

    public static PixPaymentResponse from(Order order) {
        if (order.paymentBrCode == null) {
            return null;
        }
        return new PixPaymentResponse(order.paymentBrCode, order.paymentQrCodeBase64, order.paymentExpiresAt);
    }
}
