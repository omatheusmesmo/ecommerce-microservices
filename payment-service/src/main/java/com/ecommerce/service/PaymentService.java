package com.ecommerce.service;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentStatus;
import com.ecommerce.gateway.ChargeResult;
import com.ecommerce.gateway.PaymentGateway;
import com.ecommerce.outbox.PaymentEventPublisher;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import org.jboss.logging.Logger;

/**
 * Charges an order through the configured {@link PaymentGateway}, records the result and
 * announces it in the same transaction.
 *
 * <p>Processing is idempotent per order. A repeated command, which the SAGA sends when a
 * reply is lost, does not charge again: it announces what is already recorded, even if the
 * repeat carries a different amount.
 */
@ApplicationScoped
public class PaymentService {

    private static final Logger LOG = Logger.getLogger(PaymentService.class);
    private static final String NO_CURRENCY = "XXX";
    static final String CANCELLED_REASON = "The order was cancelled";

    private final PaymentEventPublisher eventPublisher;
    private final PaymentGateway gateway;

    @Inject
    public PaymentService(PaymentEventPublisher eventPublisher, PaymentGateway gateway) {
        this.eventPublisher = eventPublisher;
        this.gateway = gateway;
    }

    @Transactional
    public PaymentOutcome process(ProcessPaymentCommand command) {
        Payment payment = Payment.findById(command.orderId());
        if (payment == null) {
            payment = record(command, gateway.charge(command));
            payment.persist();
            LOG.infof("Payment for order %d %s", command.orderId(), payment.status);
        } else {
            LOG.infof("Payment for order %d already %s, announcing it again", command.orderId(), payment.status);
        }

        PaymentOutcome outcome = PaymentOutcomes.of(payment);
        eventPublisher.publish(outcome);
        return outcome;
    }

    /**
     * Stops honouring a Pix that is still waiting for payment because its order was cancelled. The
     * order is already compensating, so nothing is announced. A payment that was already approved
     * or declined is left as it is, and a Pix paid after this is handled like one paid after it
     * was declined: counted, logged and left for a refund.
     */
    @Transactional
    public void cancel(long orderId) {
        Payment payment = Payment.findById(orderId, LockModeType.PESSIMISTIC_WRITE);
        if (payment == null || payment.status != PaymentStatus.PENDING) {
            LOG.debugf("Nothing to cancel for order %d", orderId);
            return;
        }
        payment.status = PaymentStatus.DECLINED;
        payment.declineReason = CANCELLED_REASON;
        LOG.infof("Payment for order %d cancelled with its order", orderId);
    }

    private Payment record(ProcessPaymentCommand command, ChargeResult result) {
        BigDecimal amount = command.amount() == null ? BigDecimal.ZERO : command.amount();
        String currency = command.currency() == null ? NO_CURRENCY : command.currency();
        return switch (result) {
            case ChargeResult.Approved approved -> Payment.approved(command.orderId(), amount, currency);
            case ChargeResult.Declined(var reason) -> Payment.declined(command.orderId(), amount, currency, reason);
            case ChargeResult.Pending(var chargeId, var brCode, var qrCodeBase64, var expiresAt) ->
                Payment.pending(command.orderId(), amount, currency, chargeId, brCode, qrCodeBase64, expiresAt);
        };
    }
}
