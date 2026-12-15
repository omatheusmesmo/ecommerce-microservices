package com.ecommerce.gateway;

import com.ecommerce.command.ProcessPaymentCommand;
import java.math.BigDecimal;

/**
 * Decides with a deterministic local rule instead of calling a gateway, so both outcomes can be
 * exercised end to end. A command with a missing or non-positive amount, or no currency, is
 * declined, and so is one above the approval limit; everything else is approved.
 */
public class LocalPaymentGateway implements PaymentGateway {

    private final BigDecimal approvalLimit;

    public LocalPaymentGateway(BigDecimal approvalLimit) {
        this.approvalLimit = approvalLimit;
    }

    @Override
    public ChargeResult charge(ProcessPaymentCommand command) {
        if (command.amount() == null
                || command.currency() == null
                || command.amount().signum() <= 0) {
            return new ChargeResult.Declined("Invalid amount or currency");
        }
        if (command.amount().compareTo(approvalLimit) > 0) {
            return new ChargeResult.Declined("Amount exceeds the approval limit");
        }
        return new ChargeResult.Approved();
    }

    @Override
    public ChargeResult chargeCard(long orderId, BigDecimal amount, String currency, CardPayment card) {
        return charge(new ProcessPaymentCommand(orderId, amount, currency));
    }
}
