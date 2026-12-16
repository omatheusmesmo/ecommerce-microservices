package com.ecommerce.consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import au.com.dius.pact.consumer.MessagePactBuilder;
import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.consumer.junit5.ProviderType;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.V4Interaction;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import com.ecommerce.event.StockRejectedEvent;
import com.ecommerce.event.StockReplyEvent;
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
 * What the order-service expects of the stock replies the product-service sends back to the
 * SAGA: the {@code eventId} and {@code eventType} headers the consumer insists on, and the
 * payload fields the handler reads. The pact is written to {@code contracts/pacts} and
 * verified against the product-service in its build.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "product-service", providerType = ProviderType.ASYNCH, pactVersion = PactSpecVersion.V4)
class StockRepliesContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final String UUID_EXAMPLE = "3f2b8c1e-7a4d-4e9b-9c1a-5d6e7f8a9b0c";

    @Pact(consumer = "order-service", provider = "product-service")
    V4Pact stockReserved(MessagePactBuilder builder) {
        return reply(builder, "a stock reserved reply", "StockReserved", base());
    }

    @Pact(consumer = "order-service", provider = "product-service")
    V4Pact stockRejected(MessagePactBuilder builder) {
        PactDslJsonBody body = base().stringType("reason", "Insufficient stock for product 507f1f77bcf86cd799439011");
        return reply(builder, "a stock rejected reply", "StockRejected", body);
    }

    @Pact(consumer = "order-service", provider = "product-service")
    V4Pact stockConfirmed(MessagePactBuilder builder) {
        return reply(builder, "a stock confirmed reply", "StockConfirmed", base());
    }

    @Pact(consumer = "order-service", provider = "product-service")
    V4Pact stockReleased(MessagePactBuilder builder) {
        return reply(builder, "a stock released reply", "StockReleased", base());
    }

    @Test
    @PactTestFor(pactMethod = "stockReserved")
    void aStockReservedReply_isHandedToTheSagaWithItsHeadersAndOrderId(
            List<V4Interaction.AsynchronousMessage> messages) {
        Seen seen = consume(messages.get(0));

        assertEquals("StockReserved", seen.eventType);
        assertEquals(UUID_EXAMPLE, seen.eventId);
        assertEquals(42L, MAPPER.readValue(seen.payload, StockReplyEvent.class).orderId());
    }

    @Test
    @PactTestFor(pactMethod = "stockRejected")
    void aStockRejectedReply_carriesTheReasonTheSagaRecords(List<V4Interaction.AsynchronousMessage> messages) {
        Seen seen = consume(messages.get(0));

        assertEquals("StockRejected", seen.eventType);
        StockRejectedEvent rejected = MAPPER.readValue(seen.payload, StockRejectedEvent.class);
        assertEquals(42L, rejected.orderId());
        assertEquals("Insufficient stock for product 507f1f77bcf86cd799439011", rejected.reason());
    }

    @Test
    @PactTestFor(pactMethod = "stockConfirmed")
    void aStockConfirmedReply_isHandedToTheSaga(List<V4Interaction.AsynchronousMessage> messages) {
        Seen seen = consume(messages.get(0));

        assertEquals("StockConfirmed", seen.eventType);
        assertEquals(42L, MAPPER.readValue(seen.payload, StockReplyEvent.class).orderId());
    }

    @Test
    @PactTestFor(pactMethod = "stockReleased")
    void aStockReleasedReply_isHandedToTheSaga(List<V4Interaction.AsynchronousMessage> messages) {
        Seen seen = consume(messages.get(0));

        assertEquals("StockReleased", seen.eventType);
        assertEquals(42L, MAPPER.readValue(seen.payload, StockReplyEvent.class).orderId());
    }

    private static PactDslJsonBody base() {
        return new PactDslJsonBody().integerType("orderId", 42L);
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
        StockReplyConsumer consumer = new StockReplyConsumer();
        consumer.replyHandler = new StockReplyHandler(null, MAPPER) {
            @Override
            public void apply(String eventId, String eventType, String payload) {
                seen.eventId = eventId;
                seen.eventType = eventType;
                seen.payload = payload;
            }
        };
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>("stock-replies", 0, 0L, "42", interaction.contentsAsString());
        interaction
                .getMetadata()
                .forEach((name, value) -> record.headers()
                        .add(new RecordHeader(name, String.valueOf(value).getBytes(StandardCharsets.UTF_8))));
        Message<String> message = Message.of(
                interaction.contentsAsString(),
                Metadata.of(new IncomingKafkaRecordMetadata<>(record, "stock-replies")));
        consumer.onStockReply(message).await().indefinitely();
        return seen;
    }

    private static final class Seen {
        private String eventId;
        private String eventType;
        private String payload;
    }
}
