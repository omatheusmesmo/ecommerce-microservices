package com.ecommerce.consumer;

import com.ecommerce.entity.ProcessedEvent;
import com.ecommerce.event.PaymentDeclinedEvent;
import com.ecommerce.event.PaymentPendingEvent;
import com.ecommerce.event.PaymentReplyEvent;
import com.ecommerce.saga.OrderSagaOrchestrator;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;
import tools.jackson.databind.ObjectMapper;

/**
 * Applies one payment reply to the SAGA. A separate bean from the consumer for the same reason
 * as {@link StockReplyHandler}: the dedup check, the step advance and the mark-as-processed
 * have to share a transaction, and a {@code @Transactional} method invoked from within its own
 * bean is not intercepted at all.
 */
@ApplicationScoped
public class PaymentReplyHandler {

    private static final Logger LOG = Logger.getLogger(PaymentReplyHandler.class);

    private final OrderSagaOrchestrator orchestrator;

    private final ObjectMapper objectMapper;

    @Inject
    public PaymentReplyHandler(OrderSagaOrchestrator orchestrator, ObjectMapper objectMapper) {
        this.orchestrator = orchestrator;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void apply(String eventId, String eventType, String payload) {
        if (ProcessedEvent.alreadyProcessed(eventId)) {
            LOG.infof("[KAFKA] Skipping already-processed payment reply: %s", eventId);
            return;
        }

        switch (eventType) {
            case PaymentReplyConsumer.PAYMENT_APPROVED ->
                orchestrator.onPaymentApproved(
                        objectMapper.readValue(payload, PaymentReplyEvent.class).orderId());
            case PaymentReplyConsumer.PAYMENT_PENDING -> {
                PaymentPendingEvent pending = objectMapper.readValue(payload, PaymentPendingEvent.class);
                orchestrator.onPaymentPending(
                        pending.orderId(),
                        pending.chargeId(),
                        pending.brCode(),
                        pending.qrCodeBase64(),
                        pending.paymentUrl(),
                        pending.expiresAt());
            }
            case PaymentReplyConsumer.PAYMENT_DECLINED -> {
                PaymentDeclinedEvent declined = objectMapper.readValue(payload, PaymentDeclinedEvent.class);
                orchestrator.onPaymentDeclined(declined.orderId(), declined.reason());
            }
            default -> {
                LOG.debugf("[KAFKA] Ignoring unknown payment reply: %s", eventType);
                return;
            }
        }

        new ProcessedEvent(eventId).persist();
    }
}
