package com.ecommerce.consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentStatus;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.transaction.Transactional;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

@QuarkusTest
class PaymentCommandConsumerTest {

    private static final String COMMAND_TOPIC = "outbox.event.OrderCommand";
    private static final String OUTCOME_TOPIC = "outbox.event.Payment";
    private static final String DLQ_TOPIC = "outbox.event.OrderCommand.payment-service.dlq";
    private static final AtomicLong ORDER_IDS = new AtomicLong(System.currentTimeMillis());

    @Test
    void processPayment_belowTheLimit_reachesKafkaAsPaymentApproved() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();

        send("ProcessPayment", orderId, "{\"orderId\":" + orderId + ",\"amount\":99.90,\"currency\":\"BRL\"}");

        ConsumerRecord<String, String> outcome = awaitOutcome(orderId);
        assertEquals("PaymentApproved", header(outcome, "eventType"));
        assertNotNull(header(outcome, "eventId"));
        assertTrue(outcome.value().contains("\"orderId\":" + orderId));
        assertEquals(PaymentStatus.APPROVED, findPayment(orderId).status);
    }

    @Test
    void processPayment_aboveTheLimit_reachesKafkaAsPaymentDeclined() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();

        send("ProcessPayment", orderId, "{\"orderId\":" + orderId + ",\"amount\":99999.00,\"currency\":\"BRL\"}");

        ConsumerRecord<String, String> outcome = awaitOutcome(orderId);
        assertEquals("PaymentDeclined", header(outcome, "eventType"));
        assertTrue(outcome.value().contains("approval limit"));
    }

    @Test
    void cancelPayment_declinesAPixThatWasStillPending() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();
        persistPending(orderId);

        send("CancelPayment", orderId, "{\"orderId\":" + orderId + "}");

        org.awaitility.Awaitility.await()
                .atMost(java.time.Duration.ofSeconds(30))
                .untilAsserted(() -> assertEquals(PaymentStatus.DECLINED, findPayment(orderId).status));
    }

    @Test
    void aStockCommandSharingTheTopicIsIgnored() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();
        long probe = ORDER_IDS.incrementAndGet();

        send("ReserveStock", orderId, "{\"orderId\":" + orderId + ",\"items\":[]}");
        send("ProcessPayment", probe, "{\"orderId\":" + probe + ",\"amount\":10.00,\"currency\":\"BRL\"}");

        awaitOutcome(probe);
        assertEquals(0, paymentCount(orderId));
    }

    @Test
    void aCommandWithoutAnEventTypeHeaderIsRoutedToTheDeadLetterQueue() throws Exception {
        String marker = UUID.randomUUID().toString();

        try (KafkaProducer<String, String> producer = createProducer()) {
            producer.send(new ProducerRecord<>(COMMAND_TOPIC, "no-header", "{\"marker\":\"" + marker + "\"}"))
                    .get();
        }

        assertTrue(dlqReceived(marker), "a command with no eventType header must land on the DLQ");
    }

    @Transactional
    void persistPending(long orderId) {
        Payment.pending(
                        orderId,
                        new java.math.BigDecimal("50.00"),
                        "BRL",
                        "pix_char_" + orderId,
                        "code",
                        "qr",
                        java.time.LocalDateTime.now().plusMinutes(10))
                .persist();
    }

    @Transactional
    Payment findPayment(long orderId) {
        return Payment.findById(orderId);
    }

    @Transactional
    long paymentCount(long orderId) {
        return Payment.count("orderId", orderId);
    }

    private void send(String eventType, long orderId, String json) throws Exception {
        try (KafkaProducer<String, String> producer = createProducer()) {
            ProducerRecord<String, String> record = new ProducerRecord<>(COMMAND_TOPIC, String.valueOf(orderId), json);
            record.headers()
                    .add(new RecordHeader(
                            "eventId", UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)))
                    .add(new RecordHeader("eventType", eventType.getBytes(StandardCharsets.UTF_8)));
            producer.send(record).get();
        }
    }

    private ConsumerRecord<String, String> awaitOutcome(long orderId) {
        try (KafkaConsumer<String, String> consumer = createConsumer()) {
            consumer.subscribe(List.of(OUTCOME_TOPIC));
            Optional<ConsumerRecord<String, String>> found = Optional.empty();
            long deadline = System.currentTimeMillis() + 30_000;
            while (found.isEmpty() && System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofSeconds(1))) {
                    if (String.valueOf(orderId).equals(record.key())) {
                        found = Optional.of(record);
                    }
                }
            }
            return found.orElseThrow(() -> new AssertionError("no payment outcome for order " + orderId));
        }
    }

    private boolean dlqReceived(String marker) {
        try (KafkaConsumer<String, String> consumer = createConsumer()) {
            consumer.subscribe(List.of(DLQ_TOPIC));
            long deadline = System.currentTimeMillis() + 30_000;
            while (System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofSeconds(1))) {
                    if (record.value() != null && record.value().contains(marker)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private String header(ConsumerRecord<String, String> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private KafkaProducer<String, String> createProducer() {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        return new KafkaProducer<>(props);
    }

    private KafkaConsumer<String, String> createConsumer() {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "test-group-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        return new KafkaConsumer<>(props);
    }

    private String bootstrapServers() {
        return ConfigProvider.getConfig().getValue("kafka.bootstrap.servers", String.class);
    }
}
