package com.ecommerce.event;

import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
public record PaymentDeclinedEvent(long orderId, String reason) {}
