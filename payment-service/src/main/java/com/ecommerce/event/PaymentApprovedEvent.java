package com.ecommerce.event;

import java.math.BigDecimal;

public record PaymentApprovedEvent(long orderId, BigDecimal amount, String currency) {}
