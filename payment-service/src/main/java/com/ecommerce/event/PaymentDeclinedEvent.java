package com.ecommerce.event;

public record PaymentDeclinedEvent(long orderId, String reason) {}
