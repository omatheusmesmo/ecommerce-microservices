package com.ecommerce.consumer;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ecommerce.entity.Order;
import com.ecommerce.entity.OrderItem;
import com.ecommerce.entity.OrderSaga;
import com.ecommerce.entity.OrderSagaStep;
import com.ecommerce.entity.OrderStatus;
import com.ecommerce.repository.OrderRepository;
import com.ecommerce.saga.OrderSagaOrchestrator;
import com.ecommerce.valueobject.Money;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.StringSerializer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

/**
 * Drives the order side of the SAGA over the real topics. The stock and payment services are
 * played by the test, which publishes their replies exactly as they would: keyed by order id,
 * with the {@code eventId} and {@code eventType} headers the consumers route and dedupe on.
 */
@QuarkusTest
class OrderSagaOverKafkaTest {

    private static final String STOCK_REPLIES = "product.stock.replies";
    private static final String PAYMENT_REPLIES = "outbox.event.Payment";

    @Inject
    OrderRepository orderRepository;

    @Inject
    OrderSagaOrchestrator orchestrator;

    @Test
    void approvedPaymentConfirmsTheOrder() throws Exception {
        long orderId = startSaga();

        reply(STOCK_REPLIES, "StockReserved", orderId, "{\"orderId\":" + orderId + "}");
        awaitStep(orderId, OrderSagaStep.PROCESS_PAYMENT);

        reply(
                PAYMENT_REPLIES,
                "PaymentApproved",
                orderId,
                "{\"orderId\":" + orderId + ",\"amount\":100.00,\"currency\":\"BRL\"}");
        awaitStep(orderId, OrderSagaStep.CONFIRM_STOCK);
        assertEquals(OrderStatus.PENDING, statusOf(orderId));

        reply(STOCK_REPLIES, "StockConfirmed", orderId, "{\"orderId\":" + orderId + "}");
        awaitStep(orderId, OrderSagaStep.COMPLETED);
        assertEquals(OrderStatus.CONFIRMED, statusOf(orderId));
    }

    @Test
    void declinedPaymentReleasesTheStockAndCancelsTheOrder() throws Exception {
        long orderId = startSaga();

        reply(STOCK_REPLIES, "StockReserved", orderId, "{\"orderId\":" + orderId + "}");
        awaitStep(orderId, OrderSagaStep.PROCESS_PAYMENT);

        reply(
                PAYMENT_REPLIES,
                "PaymentDeclined",
                orderId,
                "{\"orderId\":" + orderId + ",\"reason\":\"Amount exceeds the approval limit\"}");
        awaitStep(orderId, OrderSagaStep.COMPENSATING);
        assertEquals(OrderStatus.PENDING, statusOf(orderId));

        reply(STOCK_REPLIES, "StockReleased", orderId, "{\"orderId\":" + orderId + "}");
        awaitStep(orderId, OrderSagaStep.COMPENSATED);
        assertEquals(OrderStatus.CANCELLED, statusOf(orderId));
    }

    private long startSaga() {
        return inTransaction(() -> {
            Order order = new Order("Jane Doe", "jane@example.com");
            order.addItem(new OrderItem("product-1", "Product One", 2, new Money(new BigDecimal("50.00"), "BRL")));
            order.calculateTotal();
            orderRepository.persist(order);
            orchestrator.start(order);
            return order.id;
        });
    }

    private void awaitStep(long orderId, OrderSagaStep expected) {
        await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> assertEquals(expected, stepOf(orderId)));
    }

    private OrderSagaStep stepOf(long orderId) {
        return inTransaction(() -> OrderSaga.findByOrderId(orderId).orElseThrow().currentStep);
    }

    private OrderStatus statusOf(long orderId) {
        return inTransaction(() -> orderRepository.findByIdOptional(orderId).orElseThrow().status);
    }

    private <T> T inTransaction(Supplier<T> work) {
        return QuarkusTransaction.requiringNew().call(work::get);
    }

    private void reply(String topic, String eventType, long orderId, String json) throws Exception {
        Properties props = new Properties();
        props.put(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG,
                ConfigProvider.getConfig().getValue("kafka.bootstrap.servers", String.class));
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());

        try (KafkaProducer<String, String> producer = new KafkaProducer<>(props)) {
            ProducerRecord<String, String> record = new ProducerRecord<>(topic, String.valueOf(orderId), json);
            record.headers()
                    .add(new RecordHeader(
                            "eventId", UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)))
                    .add(new RecordHeader("eventType", eventType.getBytes(StandardCharsets.UTF_8)));
            producer.send(record).get();
        }
    }
}
