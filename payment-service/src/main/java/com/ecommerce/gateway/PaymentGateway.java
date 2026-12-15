package com.ecommerce.gateway;

import com.ecommerce.command.ProcessPaymentCommand;
import java.math.BigDecimal;

/**
 * Charges an order. It answers what is known right away; a gateway that cannot know yet answers
 * {@link ChargeResult.Pending} and the outcome arrives later. A failure that says nothing about
 * the customer, such as the gateway being down, is thrown rather than turned into a decline.
 */
public interface PaymentGateway {

    ChargeResult charge(ProcessPaymentCommand command);

    /**
     * Charges the card a customer entered for an order that {@link #charge} answered
     * {@link ChargeResult.AwaitingCard} to. A gateway without cards declines.
     */
    default ChargeResult chargeCard(long orderId, BigDecimal amount, String currency, CardPayment card) {
        return new ChargeResult.Declined("Card payments are not supported");
    }
}
