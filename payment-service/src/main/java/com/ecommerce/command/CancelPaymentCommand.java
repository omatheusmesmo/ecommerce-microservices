package com.ecommerce.command;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** Tells the payment-service the order was cancelled, so a Pix still waiting for payment is not honoured. */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record CancelPaymentCommand(long orderId) {}
