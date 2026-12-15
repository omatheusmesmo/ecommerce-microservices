package com.ecommerce.consumer;

import com.ecommerce.command.CancelPaymentCommand;
import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.service.PaymentService;
import io.smallrye.mutiny.Uni;
import io.smallrye.reactive.messaging.annotations.Blocking;
import io.smallrye.reactive.messaging.kafka.api.IncomingKafkaRecordMetadata;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.common.header.Header;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.jboss.logging.Logger;
import tools.jackson.databind.ObjectMapper;

/**
 * Executes the payment commands the order SAGA addresses to this service. The command topic is
 * shared with the other steps' commands, so everything not meant for this service is ignored.
 * Commands are routed on the {@code eventType} header rather than the payload shape.
 */
@ApplicationScoped
public class PaymentCommandConsumer {

    public static final String PROCESS_PAYMENT = "ProcessPayment";
    public static final String CANCEL_PAYMENT = "CancelPayment";

    private static final Logger LOG = Logger.getLogger(PaymentCommandConsumer.class);

    private final PaymentService paymentService;
    private final ObjectMapper objectMapper;

    @Inject
    public PaymentCommandConsumer(PaymentService paymentService, ObjectMapper objectMapper) {
        this.paymentService = paymentService;
        this.objectMapper = objectMapper;
    }

    @Incoming("payment-commands")
    @Blocking
    public Uni<Void> onPaymentCommand(Message<String> kafkaMessage) {
        String payload = kafkaMessage.getPayload();
        String eventType = headerOf(kafkaMessage, "eventType");

        if (eventType == null) {
            LOG.errorf("[KAFKA] Payment command without an eventType header: %s", payload);
            return Uni.createFrom()
                    .completionStage(kafkaMessage.nack(
                            new IllegalArgumentException("Payment command without an eventType header")));
        }

        try {
            if (PROCESS_PAYMENT.equals(eventType)) {
                paymentService.process(objectMapper.readValue(payload, ProcessPaymentCommand.class));
            } else if (CANCEL_PAYMENT.equals(eventType)) {
                paymentService.cancel(objectMapper
                        .readValue(payload, CancelPaymentCommand.class)
                        .orderId());
            } else {
                LOG.debugf("[KAFKA] Ignoring command not addressed to payments: %s", eventType);
            }
        } catch (Exception e) {
            LOG.errorf(e, "[KAFKA] Failed to process %s: %s", eventType, payload);
            return Uni.createFrom()
                    .completionStage(kafkaMessage.nack(
                            new IllegalStateException("Failed to process " + eventType + ": " + payload, e)));
        }

        return Uni.createFrom().completionStage(kafkaMessage.ack());
    }

    private String headerOf(Message<String> kafkaMessage, String name) {
        IncomingKafkaRecordMetadata<?, ?> metadata = kafkaMessage
                .getMetadata(IncomingKafkaRecordMetadata.class)
                .orElseThrow(() -> new IllegalStateException("Missing Kafka record metadata"));
        Header header = metadata.getHeaders().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
