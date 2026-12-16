package com.ecommerce.consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import au.com.dius.pact.consumer.MessagePactBuilder;
import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.consumer.junit5.ProviderType;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.V4Interaction;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import com.ecommerce.event.PaymentDeclinedEvent;
import com.ecommerce.event.PaymentPendingEvent;
import com.ecommerce.event.PaymentReplyEvent;
import io.smallrye.reactive.messaging.kafka.api.IncomingKafkaRecordMetadata;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.eclipse.microprofile.reactive.messaging.Metadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the order-service expects of the payment replies the payment-service announces through
 * its outbox: the {@code eventId} and {@code eventType} headers the consumer insists on, and
 * the payload fields the handler reads. The pact is written to {@code contracts/pacts} and
 * verified against the payment-service in its build.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "payment-service", providerType = ProviderType.ASYNCH, pactVersion = PactSpecVersion.V4)
class PaymentRepliesContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String DATE_TIME_PATTERN = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}.*";
    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final String UUID_EXAMPLE = "3f2b8c1e-7a4d-4e9b-9c1a-5d6e7f8a9b0c";

    @Pact(consumer = "order-service", provider = "payment-service")
    V4Pact pixPaymentPending(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .integerType("orderId", 42L)
                .stringType("chargeId", "bill_abc123")
                .stringType("brCode", "00020126580014br.gov.bcb.pix")
                .stringType("qrCodeBase64", "iVBORw0KGgo=")
                .stringMatcher("expiresAt", DATE_TIME_PATTERN, "2026-01-15T10:30:00");
        return reply(builder, "a pix payment pending reply", "PaymentPending", body);
    }

    @Pact(consumer = "order-service", provider = "payment-service")
    V4Pact cardPaymentPending(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .integerType("orderId", 42L)
                .stringType("paymentUrl", "https://pay.example.com/pay/token")
                .stringMatcher("expiresAt", DATE_TIME_PATTERN, "2026-01-15T10:30:00");
        return reply(builder, "a card payment pending reply", "PaymentPending", body);
    }

    @Pact(consumer = "order-service", provider = "payment-service")
    V4Pact paymentApproved(MessagePactBuilder builder) {
        return reply(
                builder,
                "a payment approved reply",
                "PaymentApproved",
                new PactDslJsonBody().integerType("orderId", 42L));
    }

    @Pact(consumer = "order-service", provider = "payment-service")
    V4Pact paymentDeclined(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody().integerType("orderId", 42L).stringType("reason", "Card declined");
        return reply(builder, "a payment declined reply", "PaymentDeclined", body);
    }

    @Test
    @PactTestFor(pactMethod = "pixPaymentPending")
    void aPixPaymentPendingReply_carriesTheChargeTheCustomerPays(List<V4Interaction.AsynchronousMessage> messages) {
        Seen seen = consume(messages.get(0));

        assertEquals("PaymentPending", seen.eventType);
        assertEquals(UUID_EXAMPLE, seen.eventId);
        PaymentPendingEvent pending = MAPPER.readValue(seen.payload, PaymentPendingEvent.class);
        assertEquals(42L, pending.orderId());
        assertEquals("bill_abc123", pending.chargeId());
        assertEquals("00020126580014br.gov.bcb.pix", pending.brCode());
        assertEquals("iVBORw0KGgo=", pending.qrCodeBase64());
        assertNotNull(pending.expiresAt());
    }

    @Test
    @PactTestFor(pactMethod = "cardPaymentPending")
    void aCardPaymentPendingReply_carriesThePageTheCustomerOpens(List<V4Interaction.AsynchronousMessage> messages) {
        Seen seen = consume(messages.get(0));

        assertEquals("PaymentPending", seen.eventType);
        PaymentPendingEvent pending = MAPPER.readValue(seen.payload, PaymentPendingEvent.class);
        assertEquals(42L, pending.orderId());
        assertEquals("https://pay.example.com/pay/token", pending.paymentUrl());
        assertNotNull(pending.expiresAt());
    }

    @Test
    @PactTestFor(pactMethod = "paymentApproved")
    void aPaymentApprovedReply_namesTheOrder(List<V4Interaction.AsynchronousMessage> messages) {
        Seen seen = consume(messages.get(0));

        assertEquals("PaymentApproved", seen.eventType);
        assertEquals(
                42L, MAPPER.readValue(seen.payload, PaymentReplyEvent.class).orderId());
    }

    @Test
    @PactTestFor(pactMethod = "paymentDeclined")
    void aPaymentDeclinedReply_carriesTheReasonTheSagaRecords(List<V4Interaction.AsynchronousMessage> messages) {
        Seen seen = consume(messages.get(0));

        assertEquals("PaymentDeclined", seen.eventType);
        PaymentDeclinedEvent declined = MAPPER.readValue(seen.payload, PaymentDeclinedEvent.class);
        assertEquals(42L, declined.orderId());
        assertEquals("Card declined", declined.reason());
    }

    private static V4Pact reply(
            MessagePactBuilder builder, String description, String eventType, PactDslJsonBody body) {
        return builder.expectsToReceive(description)
                .withMetadata(metadata -> {
                    metadata.add("eventType", eventType);
                    metadata.matchRegex("eventId", UUID_PATTERN, UUID_EXAMPLE);
                })
                .withContent(body)
                .toPact(V4Pact.class);
    }

    private static Seen consume(V4Interaction.AsynchronousMessage interaction) {
        Seen seen = new Seen();
        PaymentReplyConsumer consumer = new PaymentReplyConsumer();
        consumer.replyHandler = new PaymentReplyHandler(null, MAPPER) {
            @Override
            public void apply(String eventId, String eventType, String payload) {
                seen.eventId = eventId;
                seen.eventType = eventType;
                seen.payload = payload;
            }
        };
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>("payment-replies", 0, 0L, "42", interaction.contentsAsString());
        interaction
                .getMetadata()
                .forEach((name, value) -> record.headers()
                        .add(new RecordHeader(name, String.valueOf(value).getBytes(StandardCharsets.UTF_8))));
        Message<String> message = Message.of(
                interaction.contentsAsString(),
                Metadata.of(new IncomingKafkaRecordMetadata<>(record, "payment-replies")));
        consumer.onPaymentReply(message).await().indefinitely();
        return seen;
    }

    private static final class Seen {
        private String eventId;
        private String eventType;
        private String payload;
    }
}
