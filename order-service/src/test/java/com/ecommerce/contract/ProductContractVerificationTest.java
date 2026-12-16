package com.ecommerce.contract;

import au.com.dius.pact.provider.MessageAndMetadata;
import au.com.dius.pact.provider.PactVerifyProvider;
import au.com.dius.pact.provider.junit5.MessageTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Consumer;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import com.ecommerce.command.ConfirmStockReservationCommand;
import com.ecommerce.command.ReleaseStockCommand;
import com.ecommerce.command.ReserveStockCommand;
import com.ecommerce.entity.OrderStatus;
import com.ecommerce.entity.OutboxEvent;
import com.ecommerce.event.OrderCreatedEvent;
import com.ecommerce.event.OrderItemEvent;
import com.ecommerce.outbox.OrderCommandPublisher;
import com.ecommerce.valueobject.Money;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies what this service sends the product-service against what the product-service reads
 * of it, as recorded in {@code contracts/pacts}: the stock commands, with the {@code eventType}
 * header the outbox router puts on the Kafka record taken from the publisher, and the order
 * created event, with the {@code eventId} header taken from a new {@link OutboxEvent}, which is
 * where the Debezium routing takes it from. A pact file holds every interaction of a pair, so
 * one class verifies them all.
 */
@Provider("order-service")
@Consumer("product-service")
@PactFolder("../contracts/pacts")
class ProductContractVerificationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @BeforeEach
    void useThisClassAsTheSourceOfMessages(PactVerificationContext context) {
        context.setTarget(new MessageTestTarget(List.of("com.ecommerce.contract")));
    }

    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void theMessagesMatchWhatTheProductServiceExpects(PactVerificationContext context) {
        context.verifyInteraction();
    }

    @PactVerifyProvider("a reserve stock command")
    MessageAndMetadata reserveStock() {
        return message(
                OrderCommandPublisher.RESERVE_STOCK,
                new ReserveStockCommand(42L, List.of(new ReserveStockCommand.Item("507f1f77bcf86cd799439011", 2))));
    }

    @PactVerifyProvider("a confirm stock reservation command")
    MessageAndMetadata confirmStockReservation() {
        return message(OrderCommandPublisher.CONFIRM_STOCK_RESERVATION, new ConfirmStockReservationCommand(42L));
    }

    @PactVerifyProvider("a release stock command")
    MessageAndMetadata releaseStock() {
        return message(OrderCommandPublisher.RELEASE_STOCK, new ReleaseStockCommand(42L));
    }

    @PactVerifyProvider("a placed order announced on order-events")
    MessageAndMetadata orderCreated() {
        OrderItemEvent item = new OrderItemEvent("507f1f77bcf86cd799439011", "Mouse", 2, brl("49.90"), brl("99.80"));
        String payload = MAPPER.writeValueAsString(new OrderCreatedEvent(
                42L,
                "Ana Souza",
                "ana@example.com",
                OrderStatus.PENDING.name(),
                brl("109.80"),
                brl("10.00"),
                List.of(item),
                LocalDateTime.of(2026, 12, 15, 22, 47, 47, 123456000)));
        OutboxEvent outbox = new OutboxEvent("Order", "42", "OrderCreated", payload);
        return new MessageAndMetadata(
                payload.getBytes(StandardCharsets.UTF_8), Map.of("eventId", outbox.eventId.toString()));
    }

    private static MessageAndMetadata message(String eventType, Object command) {
        return new MessageAndMetadata(
                MAPPER.writeValueAsString(command).getBytes(StandardCharsets.UTF_8), Map.of("eventType", eventType));
    }

    private static Money brl(String amount) {
        return new Money(new BigDecimal(amount), "BRL");
    }
}
