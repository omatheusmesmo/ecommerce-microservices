package com.ecommerce.command;

import com.ecommerce.entity.PaymentMethod;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.math.BigDecimal;

/**
 * Asks the payment-service to charge an order. The order id keys the payment. A missing method
 * means a Pix.
 */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProcessPaymentCommand(long orderId, BigDecimal amount, String currency, String method) {

    public ProcessPaymentCommand(long orderId, BigDecimal amount, String currency) {
        this(orderId, amount, currency, null);
    }

    @JsonIgnore
    public PaymentMethod paymentMethod() {
        return PaymentMethod.from(method);
    }
}
