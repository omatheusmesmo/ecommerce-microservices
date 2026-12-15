package com.ecommerce.gateway;

import com.ecommerce.command.ProcessPaymentCommand;

/**
 * Charges an order. It answers what is known right away; a gateway that cannot know yet answers
 * {@link ChargeResult.Pending} and the outcome arrives later. A failure that says nothing about
 * the customer, such as the gateway being down, is thrown rather than turned into a decline.
 */
public interface PaymentGateway {

    ChargeResult charge(ProcessPaymentCommand command);
}
