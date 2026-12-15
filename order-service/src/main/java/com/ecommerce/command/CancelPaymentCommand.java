package com.ecommerce.command;

import io.quarkus.runtime.annotations.RegisterForReflection;

/** Tells the payment-service the order was cancelled, so a Pix still waiting for payment is not honoured. */
@RegisterForReflection
public record CancelPaymentCommand(long orderId) {}
