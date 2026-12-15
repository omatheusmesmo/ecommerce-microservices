package com.ecommerce.service;

import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentMethod;
import com.ecommerce.entity.PaymentStatus;
import com.ecommerce.entity.ProcessedEvent;
import com.ecommerce.gateway.PixStatusChecker;
import com.ecommerce.outbox.PaymentEventPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Settles the Pix payments that were left pending. A Pix is paid when AbacatePay says so, through
 * the webhook, or expires when the time runs out: AbacatePay sends nothing for an expired Pix, so
 * the expiry is ours.
 *
 * <p>The webhook can be late or lost, since AbacatePay retries a failed delivery only after minutes.
 * So before declining a Pix that ran out, the charge is read back from AbacatePay: one that was
 * paid is approved, and only one that was not is declined. If AbacatePay cannot be reached the
 * payment stays pending and the next run tries again. Each payment is settled in its own
 * transaction, under a lock, so a webhook that arrives meanwhile leaves it in exactly one state.
 */
@ApplicationScoped
public class PixSettlementService {

    private static final Logger LOG = Logger.getLogger(PixSettlementService.class);
    static final String EXPIRED_REASON = "The Pix expired before it was paid";
    static final String CARD_EXPIRED_REASON = "The card was not paid in time";
    static final String UNKNOWN_CHARGE_METRIC = "payment.paid.unknown.charge";
    static final String PAID_AFTER_DECLINE_METRIC = "payment.paid.after.decline";

    private final PaymentEventPublisher eventPublisher;
    private final PixStatusChecker statusChecker;
    private final MeterRegistry meterRegistry;
    private final Duration expiryGrace;

    @Inject
    public PixSettlementService(
            PaymentEventPublisher eventPublisher,
            PixStatusChecker statusChecker,
            MeterRegistry meterRegistry,
            @ConfigProperty(name = "payment.abacatepay.expiry-grace") Duration expiryGrace) {
        this.eventPublisher = eventPublisher;
        this.statusChecker = statusChecker;
        this.meterRegistry = meterRegistry;
        this.expiryGrace = expiryGrace;
    }

    /**
     * Marks the payment of a charge as approved. An event already seen, or a charge that is not
     * pending, changes nothing.
     */
    @Transactional
    public void confirmPaid(String webhookEventId, String chargeId, String orderId) {
        if (ProcessedEvent.alreadyProcessed(webhookEventId)) {
            LOG.debugf("Webhook event %s already processed", webhookEventId);
            return;
        }
        new ProcessedEvent(webhookEventId).persist();

        Payment payment = Payment.find("providerChargeId", chargeId)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .firstResult();
        if (payment == null) {
            payment = cardOfOrder(orderId);
        }
        if (payment == null) {
            meterRegistry.counter(UNKNOWN_CHARGE_METRIC).increment();
            LOG.errorf(
                    "Webhook event %s is for charge %s, which no payment knows: if it was paid, it must be refunded",
                    webhookEventId, chargeId);
            return;
        }
        if (payment.providerChargeId == null) {
            payment.providerChargeId = chargeId;
        }
        approveIfPending(payment);
    }

    /**
     * The card payment the metadata of a charge points to, for a charge whose id was never stored
     * because the gateway did not answer. Only a card payment that no charge is recorded for is
     * accepted, and the metadata is ours, sent when the card was charged.
     */
    private Payment cardOfOrder(String orderId) {
        if (orderId == null) {
            return null;
        }
        try {
            Payment payment = Payment.findById(Long.parseLong(orderId), LockModeType.PESSIMISTIC_WRITE);
            return payment != null && payment.method == PaymentMethod.CARD && payment.providerChargeId == null
                    ? payment
                    : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Settles every pending Pix whose time ran out, grace included, and returns how many changed. */
    public int expireOverdue() {
        LocalDateTime threshold = LocalDateTime.now().minus(expiryGrace);
        List<Long> overdue = QuarkusTransaction.requiringNew()
                .call(() ->
                        Payment.<Payment>find("status = ?1 and expiresAt < ?2", PaymentStatus.PENDING, threshold)
                                .stream()
                                .map(payment -> payment.orderId)
                                .toList());

        int settled = 0;
        for (Long orderId : overdue) {
            try {
                if (QuarkusTransaction.requiringNew().call(() -> settleOverdue(orderId))) {
                    settled++;
                }
            } catch (RuntimeException e) {
                LOG.warnf(e, "Could not settle the overdue Pix of order %d, it stays pending", orderId);
            }
        }
        return settled;
    }

    private boolean settleOverdue(Long orderId) {
        Payment payment = Payment.findById(orderId, LockModeType.PESSIMISTIC_WRITE);
        if (payment == null || payment.status != PaymentStatus.PENDING) {
            return false;
        }
        if (payment.providerChargeId == null) {
            payment.status = PaymentStatus.DECLINED;
            payment.declineReason = CARD_EXPIRED_REASON;
            eventPublisher.publish(PaymentOutcomes.of(payment));
            LOG.infof("Payment for order %d expired before a card was charged", payment.orderId);
            return true;
        }
        if (payment.method == PaymentMethod.CARD) {
            LOG.warnf(
                    "Card charge %s of order %d is still unconfirmed, leaving the payment pending for its webhook",
                    payment.providerChargeId, payment.orderId);
            return false;
        }
        String status = statusChecker.statusOf(payment.providerChargeId);
        switch (status) {
            case "PAID", "APPROVED" -> {
                return approveIfPending(payment);
            }
            case "PENDING", "EXPIRED", "CANCELLED", "FAILED" -> {
                payment.status = PaymentStatus.DECLINED;
                payment.declineReason = EXPIRED_REASON;
                eventPublisher.publish(PaymentOutcomes.of(payment));
                LOG.infof("Payment for order %d expired", payment.orderId);
                return true;
            }
            default -> {
                LOG.warnf(
                        "Charge %s of order %d is %s at AbacatePay, leaving the payment pending",
                        payment.providerChargeId, payment.orderId, status);
                return false;
            }
        }
    }

    private boolean approveIfPending(Payment payment) {
        if (payment.status == PaymentStatus.DECLINED) {
            meterRegistry.counter(PAID_AFTER_DECLINE_METRIC).increment();
            LOG.errorf(
                    "Charge %s of order %d was paid after it was declined (%s): the money must be refunded",
                    payment.providerChargeId, payment.orderId, payment.declineReason);
            return false;
        }
        if (payment.status == PaymentStatus.APPROVED) {
            return false;
        }
        payment.status = PaymentStatus.APPROVED;
        eventPublisher.publish(PaymentOutcomes.of(payment));
        LOG.infof("Payment for order %d approved by charge %s", payment.orderId, payment.providerChargeId);
        return true;
    }
}
