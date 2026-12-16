package com.ecommerce.contract;

import au.com.dius.pact.provider.PactVerifyProvider;
import au.com.dius.pact.provider.junit5.MessageTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Consumer;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import com.ecommerce.entity.StockChangedReason;
import com.ecommerce.event.ProductCreatedEvent;
import com.ecommerce.event.StockChangedEvent;
import com.ecommerce.valueobject.Money;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies the events of this service against what the notification-service expects of them, as
 * recorded in {@code contracts/pacts}. Each message is an event the service publishes, serialized
 * the way the Kafka channel does.
 */
@Provider("product-service")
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

    @PactVerifyProvider("a product created event")
    String productCreated() {
        return MAPPER.writeValueAsString(new ProductCreatedEvent(
                "507f1f77bcf86cd799439011", "Mouse", "cat-1", new Money(new BigDecimal("49.90"), "BRL"), 12, AT));
    }

    @PactVerifyProvider("a stock changed event")
    String stockChanged() {
        return MAPPER.writeValueAsString(
                new StockChangedEvent("507f1f77bcf86cd799439011", "Mouse", 10, 7, StockChangedReason.PURCHASE, AT));
    }
}
