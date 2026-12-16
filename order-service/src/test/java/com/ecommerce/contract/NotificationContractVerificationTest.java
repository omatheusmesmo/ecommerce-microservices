package com.ecommerce.contract;

import au.com.dius.pact.provider.PactVerifyProvider;
import au.com.dius.pact.provider.junit5.MessageTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Consumer;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import com.ecommerce.entity.OrderStatus;
import com.ecommerce.event.OrderCreatedEvent;
import com.ecommerce.event.OrderItemEvent;
import com.ecommerce.event.OrderStatusChangedEvent;
import com.ecommerce.valueobject.Money;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies the events this service writes to the outbox against what the notification-service
 * expects of them, as recorded in {@code contracts/pacts}. Each message is the payload of an event,
 * serialized the way the outbox does.
 */
@Provider("order-service")
@Consumer("notification-service")
@PactFolder("../contracts/pacts")
class NotificationContractVerificationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 15, 22, 47, 47, 123456000);

    @BeforeEach
    void useThisClassAsTheSourceOfMessages(PactVerificationContext context) {
        context.setTarget(new MessageTestTarget(List.of("com.ecommerce.contract")));
    }

    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void theEventsMatchWhatTheNotificationServiceExpects(PactVerificationContext context) {
        context.verifyInteraction();
    }

    @PactVerifyProvider("an order created event")
    String orderCreated() {
        OrderItemEvent item = new OrderItemEvent("507f1f77bcf86cd799439011", "Mouse", 2, brl("49.90"), brl("99.80"));
        return MAPPER.writeValueAsString(new OrderCreatedEvent(
                42L,
                "Ana Souza",
                "ana@example.com",
                OrderStatus.PENDING.name(),
                brl("109.80"),
                brl("10.00"),
                List.of(item),
                AT));
    }

    @PactVerifyProvider("an order status changed event")
    String orderStatusChanged() {
        return MAPPER.writeValueAsString(
                new OrderStatusChangedEvent(42L, OrderStatus.PENDING, OrderStatus.CONFIRMED, "ana@example.com", AT));
    }

    private static Money brl(String amount) {
        return new Money(new BigDecimal(amount), "BRL");
    }
}
