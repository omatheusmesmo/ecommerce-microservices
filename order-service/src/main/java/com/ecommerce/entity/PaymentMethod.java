package com.ecommerce.entity;

/** How the customer pays an order: a Pix paid in the banking app, or a card entered on a payment page. */
public enum PaymentMethod {
    PIX,
    CARD;

    public static PaymentMethod from(String value) {
        return value == null || value.isBlank() ? PIX : valueOf(value.trim().toUpperCase());
    }
}
