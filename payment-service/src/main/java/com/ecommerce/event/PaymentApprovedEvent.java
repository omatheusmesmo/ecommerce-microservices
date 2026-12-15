package com.ecommerce.event;

import io.quarkus.runtime.annotations.RegisterForReflection;
import java.math.BigDecimal;

@RegisterForReflection
public record PaymentApprovedEvent(long orderId, BigDecimal amount, String currency) {}
