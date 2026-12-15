package com.ecommerce.outbox;

import com.ecommerce.event.PaymentApprovedEvent;
import com.ecommerce.event.PaymentDeclinedEvent;
import com.ecommerce.event.PaymentPendingEvent;
import com.ecommerce.service.PaymentOutcome;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * Announces a payment outcome through the outbox, in the caller's transaction, so the
 * recorded decision and the message telling the order SAGA about it commit together. The
 * {@code eventType} header, not the payload shape, is what the order-service routes on.
 */
@ApplicationScoped
public class PaymentEventPublisher {

    public static final String PAYMENT_PENDING = "PaymentPending";
    public static final String PAYMENT_APPROVED = "PaymentApproved";
    public static final String PAYMENT_DECLINED = "PaymentDeclined";

    static final String AGGREGATE_TYPE = "Payment";

    private final OutboxWriter outboxWriter;

    private final String publicBaseUrl;

    @Inject
    public PaymentEventPublisher(
            OutboxWriter outboxWriter, @ConfigProperty(name = "payment.public-base-url") String publicBaseUrl) {
        this.outboxWriter = outboxWriter;
        this.publicBaseUrl =
                publicBaseUrl.endsWith("/") ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1) : publicBaseUrl;
    }

    private String paymentUrl(String payToken) {
        return payToken == null ? null : publicBaseUrl + "/pay/" + payToken;
    }

    public void publish(PaymentOutcome outcome) {
        switch (outcome) {
            case PaymentOutcome.Pending(
                    long orderId,
                    var method,
                    var chargeId,
                    var brCode,
                    var qrCodeBase64,
                    var payToken,
                    var expiresAt) ->
                outboxWriter.write(
                        AGGREGATE_TYPE,
                        orderId,
                        PAYMENT_PENDING,
                        new PaymentPendingEvent(
                                orderId,
                                method.name(),
                                chargeId,
                                brCode,
                                qrCodeBase64,
                                paymentUrl(payToken),
                                expiresAt));
            case PaymentOutcome.Approved(long orderId, var amount, var currency) ->
                outboxWriter.write(
                        AGGREGATE_TYPE, orderId, PAYMENT_APPROVED, new PaymentApprovedEvent(orderId, amount, currency));
            case PaymentOutcome.Declined(long orderId, var reason) ->
                outboxWriter.write(
                        AGGREGATE_TYPE, orderId, PAYMENT_DECLINED, new PaymentDeclinedEvent(orderId, reason));
        }
    }
}
