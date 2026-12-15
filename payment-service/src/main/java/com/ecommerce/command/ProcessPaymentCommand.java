package com.ecommerce.command;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;

/** Asks the payment-service to charge an order. The order id keys the payment. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProcessPaymentCommand(long orderId, BigDecimal amount, String currency) {}
