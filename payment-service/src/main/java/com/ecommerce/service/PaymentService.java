package com.ecommerce.service;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.Payment;
import com.ecommerce.outbox.PaymentEventPublisher;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Decides and records a payment, then announces the outcome in the same transaction.
 *
 * <p>There is no external gateway: the decision is a deterministic local rule, so both
 * outcomes can be exercised end to end. A command with a missing or non-positive amount, or no
 * currency, is declined, and so is one above {@code payment.approval-limit}; everything else is
 * approved.
 *
 * <p>Processing is idempotent per order. A repeated command, which the SAGA sends when a
 * reply is lost, does not decide again: it announces the outcome already recorded, even if
 * the repeat carries a different amount.
 */
@ApplicationScoped
public class PaymentService {

    private static final Logger LOG = Logger.getLogger(PaymentService.class);
    private static final String NO_CURRENCY = "XXX";

    private final PaymentEventPublisher eventPublisher;
    private final BigDecimal approvalLimit;

    @Inject
    public PaymentService(
            PaymentEventPublisher eventPublisher,
            @ConfigProperty(name = "payment.approval-limit") BigDecimal approvalLimit) {
        this.eventPublisher = eventPublisher;
        this.approvalLimit = approvalLimit;
    }

    @Transactional
    public PaymentOutcome process(ProcessPaymentCommand command) {
        Payment payment = Payment.findById(command.orderId());

        if (payment == null) {
            payment = decide(command);
            payment.persist();
            LOG.infof("Payment for order %d %s", command.orderId(), payment.status);
        } else {
            LOG.infof("Payment for order %d already %s, announcing it again", command.orderId(), payment.status);
        }

        PaymentOutcome outcome = outcomeOf(payment);
        eventPublisher.publish(outcome);
        return outcome;
    }

    private Payment decide(ProcessPaymentCommand command) {
        BigDecimal amount = command.amount() == null ? BigDecimal.ZERO : command.amount();
        String currency = command.currency() == null ? NO_CURRENCY : command.currency();

        if (command.amount() == null || command.currency() == null || amount.signum() <= 0) {
            return Payment.declined(command.orderId(), amount, currency, "Invalid amount or currency");
        }
        if (amount.compareTo(approvalLimit) > 0) {
            return Payment.declined(command.orderId(), amount, currency, "Amount exceeds the approval limit");
        }
        return Payment.approved(command.orderId(), amount, currency);
    }

    private PaymentOutcome outcomeOf(Payment payment) {
        return switch (payment.status) {
            case APPROVED -> new PaymentOutcome.Approved(payment.orderId, payment.amount, payment.currency);
            case DECLINED -> new PaymentOutcome.Declined(payment.orderId, payment.declineReason);
        };
    }
}
