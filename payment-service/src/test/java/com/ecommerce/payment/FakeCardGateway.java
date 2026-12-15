package com.ecommerce.payment;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.gateway.CardPayment;
import com.ecommerce.gateway.ChargeResult;
import com.ecommerce.gateway.PaymentGateway;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import java.math.BigDecimal;

/** A gateway that awaits cards and answers by the token: ctok_ok approves, ctok_boom fails, any other is refused. */
@Alternative
@ApplicationScoped
public class FakeCardGateway implements PaymentGateway {

    @Override
    public ChargeResult charge(ProcessPaymentCommand command) {
        return new ChargeResult.AwaitingCard();
    }

    @Override
    public ChargeResult chargeCard(long orderId, BigDecimal amount, String currency, CardPayment card) {
        return switch (card.cardToken()) {
            case "ctok_ok" -> new ChargeResult.Approved();
            case "ctok_boom" -> throw new IllegalStateException("gateway timeout");
            default -> new ChargeResult.Declined("refused");
        };
    }
}
