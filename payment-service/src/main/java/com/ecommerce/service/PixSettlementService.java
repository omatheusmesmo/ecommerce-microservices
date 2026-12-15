package com.ecommerce.service;

import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentStatus;
import com.ecommerce.entity.ProcessedEvent;
import com.ecommerce.outbox.PaymentEventPublisher;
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
 * the expiry is ours. Both read the payment under a lock, so a payment that arrives just as the
 * expiry job runs ends up in exactly one state.
 */
@ApplicationScoped
public class PixSettlementService {

    private static final Logger LOG = Logger.getLogger(PixSettlementService.class);
    static final String EXPIRED_REASON = "The Pix expired before it was paid";

    private final PaymentEventPublisher eventPublisher;
    private final Duration expiryGrace;

    @Inject
    public PixSettlementService(
            PaymentEventPublisher eventPublisher,
            @ConfigProperty(name = "payment.abacatepay.expiry-grace") Duration expiryGrace) {
        this.eventPublisher = eventPublisher;
        this.expiryGrace = expiryGrace;
    }

    /**
     * Marks the payment of a charge as approved. An event already seen, or a charge that is not
     * pending, changes nothing.
     */
    @Transactional
    public void confirmPaid(String webhookEventId, String chargeId) {
        if (ProcessedEvent.alreadyProcessed(webhookEventId)) {
            LOG.debugf("Webhook event %s already processed", webhookEventId);
            return;
        }
        new ProcessedEvent(webhookEventId).persist();

        Payment payment = Payment.find("providerChargeId", chargeId)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .firstResult();
        if (payment == null) {
            LOG.warnf("Webhook event %s is for an unknown charge %s", webhookEventId, chargeId);
            return;
        }
        if (payment.status == PaymentStatus.DECLINED) {
            LOG.errorf(
                    "Charge %s of order %d was paid after it was declined (%s): the money must be refunded",
                    chargeId, payment.orderId, payment.declineReason);
            return;
        }
        if (payment.status == PaymentStatus.APPROVED) {
            return;
        }

        payment.status = PaymentStatus.APPROVED;
        eventPublisher.publish(PaymentOutcomes.of(payment));
        LOG.infof("Payment for order %d approved by charge %s", payment.orderId, chargeId);
    }

    /** Declines every pending Pix whose time ran out, grace included, and returns how many. */
    @Transactional
    public int expireOverdue() {
        LocalDateTime threshold = LocalDateTime.now().minus(expiryGrace);
        List<Payment> overdue = Payment.find("status = ?1 and expiresAt < ?2", PaymentStatus.PENDING, threshold)
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .list();
        for (Payment payment : overdue) {
            payment.status = PaymentStatus.DECLINED;
            payment.declineReason = EXPIRED_REASON;
            eventPublisher.publish(PaymentOutcomes.of(payment));
            LOG.infof("Payment for order %d expired", payment.orderId);
        }
        return overdue.size();
    }
}
