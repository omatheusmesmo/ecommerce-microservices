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
import com.ecommerce.enums.StockChangeReason;
import com.ecommerce.event.ProductCreatedEvent;
import com.ecommerce.event.StockChangedEvent;
import com.ecommerce.service.NotificationService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the notification-service expects of the events the product-service publishes. The pact is
 * written to {@code contracts/pacts} and verified against the product-service in its own build.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "product-service", providerType = ProviderType.ASYNCH, pactVersion = PactSpecVersion.V4)
class ProductEventsContractTest {

    private static final String DATE_TIME = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?";
    private static final String REASONS = "PURCHASE|RESTOCK|ADJUSTMENT|RETURN|DAMAGE|LOST|INITIAL";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Pact(consumer = "notification-service", provider = "product-service")
    V4Pact productCreated(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .stringType("productId", "507f1f77bcf86cd799439011")
                .stringType("name", "Mouse")
                .stringType("categoryId", "cat-1")
                .object("price")
                .decimalType("amount", 49.90)
                .stringType("currency", "BRL")
                .closeObject()
                .asBody()
                .integerType("stock", 12L)
                .stringMatcher("createdAt", DATE_TIME, "2026-12-15T22:47:47.123456");
        return builder.expectsToReceive("a product created event")
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Pact(consumer = "notification-service", provider = "product-service")
    V4Pact stockChanged(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .stringType("productId", "507f1f77bcf86cd799439011")
                .stringType("productName", "Mouse")
                .integerType("oldStock", 10L)
                .integerType("newStock", 7L)
                .stringMatcher("reason", REASONS, "PURCHASE")
                .stringMatcher("changedAt", DATE_TIME, "2026-12-15T22:47:47.123456");
        return builder.expectsToReceive("a stock changed event")
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "productCreated")
    void aProductCreatedEvent_isReadAndNotified(List<V4Interaction.AsynchronousMessage> messages) throws Exception {
        ProductCreatedEvent event = MAPPER.readValue(messages.get(0).contentsAsString(), ProductCreatedEvent.class);
        RecordingNotifications notifications = new RecordingNotifications();
        ProductEventConsumer consumer = new ProductEventConsumer();
        consumer.notificationService = notifications;

        consumer.onProductCreated(event);

        assertEquals(List.of("created:507f1f77bcf86cd799439011:Mouse:49.9"), notifications.calls);
    }

    @Test
    @PactTestFor(pactMethod = "stockChanged")
    void aStockChangedEvent_isReadAndNotified(List<V4Interaction.AsynchronousMessage> messages) throws Exception {
        StockChangedEvent event = MAPPER.readValue(messages.get(0).contentsAsString(), StockChangedEvent.class);
        RecordingNotifications notifications = new RecordingNotifications();
        ProductEventConsumer consumer = new ProductEventConsumer();
        consumer.notificationService = notifications;

        consumer.onStockChanged(event);

        assertEquals(List.of("stock:507f1f77bcf86cd799439011:Mouse:10:7:PURCHASE"), notifications.calls);
    }

    private static final class RecordingNotifications extends NotificationService {
        private final List<String> calls = new ArrayList<>();

        @Override
        public void notifyProductCreated(String productId, String productName, BigDecimal price) {
            calls.add("created:" + productId + ":" + productName + ":" + price);
        }

        @Override
        public void notifyStockChanged(
                String productId, String productName, Integer oldStock, Integer newStock, StockChangeReason reason) {
            calls.add("stock:" + productId + ":" + productName + ":" + oldStock + ":" + newStock + ":" + reason);
        }
    }
}
