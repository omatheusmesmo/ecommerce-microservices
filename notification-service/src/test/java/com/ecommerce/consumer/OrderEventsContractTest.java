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
import com.ecommerce.enums.OrderStatus;
import com.ecommerce.service.NotificationService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the notification-service expects of the events the order-service writes to the outbox. The
 * pact is written to {@code contracts/pacts} and verified against the order-service in its build.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "order-service", providerType = ProviderType.ASYNCH, pactVersion = PactSpecVersion.V4)
class OrderEventsContractTest {

    private static final String DATE_TIME = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d+)?";
    private static final String STATUSES = "PENDING|CONFIRMED|SHIPPED|DELIVERED|CANCELLED";

    @Pact(consumer = "notification-service", provider = "order-service")
    V4Pact orderCreated(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .integerType("orderId", 42L)
                .stringType("customerName", "Ana Souza")
                .stringType("customerEmail", "ana@example.com")
                .stringMatcher("status", STATUSES, "PENDING")
                .object("totalAmount")
                .decimalType("amount", 109.80)
                .stringType("currency", "BRL")
                .closeObject()
                .asBody()
                .object("shippingCost")
                .decimalType("amount", 10.00)
                .stringType("currency", "BRL")
                .closeObject()
                .asBody()
                .minArrayLike("items", 1)
                .stringType("productId", "507f1f77bcf86cd799439011")
                .stringType("productName", "Mouse")
                .integerType("quantity", 2L)
                .object("unitPrice")
                .decimalType("amount", 49.90)
                .stringType("currency", "BRL")
                .closeObject()
                .asBody()
                .object("subtotal")
                .decimalType("amount", 99.80)
                .stringType("currency", "BRL")
                .closeObject()
                .asBody()
                .closeObject()
                .asArray()
                .closeArray()
                .asBody()
                .stringMatcher("createdAt", DATE_TIME, "2026-12-15T22:47:47.123456");
        return builder.expectsToReceive("an order created event")
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Pact(consumer = "notification-service", provider = "order-service")
    V4Pact orderStatusChanged(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .integerType("orderId", 42L)
                .stringType("customerEmail", "ana@example.com")
                .stringMatcher("oldStatus", STATUSES, "PENDING")
                .stringMatcher("newStatus", STATUSES, "CONFIRMED")
                .stringMatcher("changedAt", DATE_TIME, "2026-12-15T22:47:47.123456");
        return builder.expectsToReceive("an order status changed event")
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "orderCreated")
    void anOrderCreatedEvent_isReadAndNotified(List<V4Interaction.AsynchronousMessage> messages) {
        RecordingNotifications notifications = new RecordingNotifications();

        consumerWith(notifications).onOrderEvent(messages.get(0).contentsAsString());

        assertEquals(List.of("created:42:ana@example.com:Ana Souza:109.8"), notifications.calls);
    }

    @Test
    @PactTestFor(pactMethod = "orderStatusChanged")
    void anOrderStatusChangedEvent_isReadAndNotified(List<V4Interaction.AsynchronousMessage> messages) {
        RecordingNotifications notifications = new RecordingNotifications();

        consumerWith(notifications).onOrderEvent(messages.get(0).contentsAsString());

        assertEquals(List.of("status:42:ana@example.com:PENDING:CONFIRMED"), notifications.calls);
    }

    private static OrderEventConsumer consumerWith(NotificationService notifications) {
        OrderEventConsumer consumer = new OrderEventConsumer();
        consumer.notificationService = notifications;
        consumer.objectMapper = JsonMapper.builder().build();
        return consumer;
    }

    private static final class RecordingNotifications extends NotificationService {
        private final List<String> calls = new ArrayList<>();

        @Override
        public void notifyOrderCreated(Long orderId, String customerEmail, String customerName, BigDecimal total) {
            calls.add("created:" + orderId + ":" + customerEmail + ":" + customerName + ":" + total);
        }

        @Override
        public void notifyOrderStatusChanged(
                Long orderId, String customerEmail, OrderStatus oldStatus, OrderStatus newStatus) {
            calls.add("status:" + orderId + ":" + customerEmail + ":" + oldStatus + ":" + newStatus);
        }
    }
}
