package com.ecommerce.consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import au.com.dius.pact.consumer.MessagePactBuilder;
import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.junit5.PactConsumerTestExt;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.consumer.junit5.ProviderType;
import au.com.dius.pact.core.model.PactSpecVersion;
import au.com.dius.pact.core.model.V4Interaction;
import au.com.dius.pact.core.model.V4Pact;
import au.com.dius.pact.core.model.annotations.Pact;
import com.ecommerce.event.OrderCreatedEvent;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the product-service expects of the order created event on {@code order-events}: the
 * {@code eventId} header it dedupes on, the {@code items} and {@code customerName} fields it
 * routes on, and the fields it reads to log the order. The handler persists a processed marker
 * in MongoDB, so this test reads the payload the way the consumer does and does not run the
 * handler. The pact is written to {@code contracts/pacts} and verified against the order-service
 * in its build.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "order-service", providerType = ProviderType.ASYNCH, pactVersion = PactSpecVersion.V4)
class OrderEventsContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final String UUID_EXAMPLE = "3f2b8c1e-7a4d-4e9b-9c1a-5d6e7f8a9b0c";

    @Pact(consumer = "product-service", provider = "order-service")
    V4Pact orderCreated(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .integerType("orderId", 42L)
                .stringType("customerName", "Ana Souza")
                .object("totalAmount")
                .decimalType("amount", 109.8)
                .stringType("currency", "BRL")
                .closeObject()
                .asBody()
                .minArrayLike("items", 1)
                .stringType("productId", "507f1f77bcf86cd799439011")
                .integerType("quantity", 2L)
                .closeObject()
                .asArray()
                .closeArray()
                .asBody();
        return builder.expectsToReceive("a placed order announced on order-events")
                .withMetadata(metadata -> metadata.matchRegex("eventId", UUID_PATTERN, UUID_EXAMPLE))
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "orderCreated")
    void anOrderCreatedEvent_isRoutedAndReadAsTheConsumerDoes(List<V4Interaction.AsynchronousMessage> messages) {
        V4Interaction.AsynchronousMessage interaction = messages.get(0);

        JsonNode json = MAPPER.readTree(interaction.contentsAsString());
        assertTrue(json.has("items") && json.has("customerName"));
        assertEquals(UUID_EXAMPLE, interaction.getMetadata().get("eventId"));

        OrderCreatedEvent event = MAPPER.treeToValue(json, OrderCreatedEvent.class);
        assertEquals(42L, event.orderId());
        assertEquals("Ana Souza", event.customerName());
        assertEquals(
                0,
                new java.math.BigDecimal("109.8").compareTo(event.totalAmount().amount()));
        assertEquals("507f1f77bcf86cd799439011", event.items().get(0).productId());
    }
}
