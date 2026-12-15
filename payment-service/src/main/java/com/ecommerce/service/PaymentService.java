package com.ecommerce.service;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentMethod;
import com.ecommerce.entity.PaymentStatus;
import com.ecommerce.gateway.CardPayment;
import com.ecommerce.gateway.ChargeResult;
import com.ecommerce.gateway.PaymentGateway;
import com.ecommerce.outbox.PaymentEventPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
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

    static final String CARD_DECLINED_REASON = "The card was declined";
    static final String UNCERTAIN_METRIC = "payment.card.uncertain";

    private final PaymentEventPublisher eventPublisher;
    private final PaymentGateway gateway;
    private final MeterRegistry meterRegistry;
    private final Duration cardWindow;
    private final int cardMaxAttempts;
    private final SecureRandom random = new SecureRandom();

    @Inject
    public PaymentService(
            PaymentEventPublisher eventPublisher,
            PaymentGateway gateway,
            MeterRegistry meterRegistry,
            @ConfigProperty(name = "payment.card.window") Duration cardWindow,
            @ConfigProperty(name = "payment.card.max-attempts") int cardMaxAttempts) {
        this.eventPublisher = eventPublisher;
        this.gateway = gateway;
        this.meterRegistry = meterRegistry;
        this.cardWindow = cardWindow;
        this.cardMaxAttempts = cardMaxAttempts;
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
     * Charges the card a customer entered on the payment page. The single-use token the card was
     * exchanged for lives 60 seconds, so this is a request of the customer and not a command of the
     * SAGA. The payment is locked while the gateway is called, which keeps a double click from
     * charging twice, and AbacatePay ignores the external id of a card charge so nothing else would.
     *
     * <p>A refusal lets the customer try another card, up to the limit, after which the payment is
     * declined. A failure that does not say whether the card was charged, a timeout above all,
     * closes the payment to further attempts instead of risking a second charge, and is counted
     * and logged for a person to reconcile.
     */
    @Transactional
    public CardResult payByCard(String payToken, CardPayment card) {
        Payment payment = Payment.find("payToken", payToken)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .firstResult();
        if (!acceptsCard(payment)) {
            return CardResult.CLOSED;
        }
        ChargeResult result;
        try {
            result = gateway.chargeCard(payment.orderId, payment.amount, payment.currency, card);
        } catch (RuntimeException e) {
            payment.cardAttempts = cardMaxAttempts;
            meterRegistry.counter(UNCERTAIN_METRIC).increment();
            LOG.errorf(
                    e,
                    "The gateway did not say whether the card of order %d was charged, closing the payment to"
                            + " new attempts",
                    payment.orderId);
            return CardResult.UNCERTAIN;
        }
        return switch (result) {
            case ChargeResult.Approved approved -> {
                payment.status = PaymentStatus.APPROVED;
                eventPublisher.publish(PaymentOutcomes.of(payment));
                LOG.infof("Payment for order %d approved by card", payment.orderId);
                yield CardResult.APPROVED;
            }
            case ChargeResult.Pending pending -> {
                payment.providerChargeId = pending.chargeId();
                LOG.infof("Card charge %s of order %d waits for its confirmation", pending.chargeId(), payment.orderId);
                yield CardResult.PROCESSING;
            }
            case ChargeResult.Declined declined -> declineCard(payment);
            case ChargeResult.AwaitingCard awaiting ->
                throw new IllegalStateException("A gateway cannot await a card for a card");
        };
    }

    /** What the payment page shows before a card is entered; empty when the payment accepts no card. */
    @Transactional
    public Optional<Payment> openCardPayment(String payToken) {
        Payment payment = Payment.find("payToken", payToken).firstResult();
        return acceptsCard(payment) ? Optional.of(payment) : Optional.empty();
    }

    private boolean acceptsCard(Payment payment) {
        return payment != null
                && payment.status == PaymentStatus.PENDING
                && payment.method == PaymentMethod.CARD
                && payment.providerChargeId == null
                && payment.cardAttempts < cardMaxAttempts
                && payment.expiresAt.isAfter(LocalDateTime.now());
    }

    private CardResult declineCard(Payment payment) {
        payment.cardAttempts++;
        if (payment.cardAttempts < cardMaxAttempts) {
            LOG.infof("Card of order %d declined, attempt %d", payment.orderId, payment.cardAttempts);
            return CardResult.DECLINED;
        }
        payment.status = PaymentStatus.DECLINED;
        payment.declineReason = CARD_DECLINED_REASON;
        eventPublisher.publish(PaymentOutcomes.of(payment));
        LOG.infof("Payment for order %d declined after %d cards", payment.orderId, payment.cardAttempts);
        return CardResult.DECLINED_FINAL;
    }

    private String newPayToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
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
            case ChargeResult.AwaitingCard awaiting ->
                Payment.awaitingCard(
                        command.orderId(),
                        amount,
                        currency,
                        newPayToken(),
                        LocalDateTime.now().plus(cardWindow));
        };
    }
}
