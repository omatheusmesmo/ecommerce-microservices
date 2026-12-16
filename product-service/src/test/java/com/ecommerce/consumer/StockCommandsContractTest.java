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
import com.ecommerce.entity.StockReservation;
import com.ecommerce.event.ReserveStockCommand;
import com.ecommerce.messaging.StockReplyProducer;
import com.ecommerce.service.ReservationOutcome;
import com.ecommerce.service.StockReservationService;
import io.smallrye.reactive.messaging.kafka.api.IncomingKafkaRecordMetadata;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.eclipse.microprofile.reactive.messaging.Metadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the product-service expects of the stock commands the order-service sends through the
 * outbox: the payload and the {@code eventType} header that selects the handler. The pact is
 * written to {@code contracts/pacts} and verified against the order-service in its build.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "order-service", providerType = ProviderType.ASYNCH, pactVersion = PactSpecVersion.V4)
class StockCommandsContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Pact(consumer = "product-service", provider = "order-service")
    V4Pact reserveStock(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .integerType("orderId", 42L)
                .minArrayLike("items", 1)
                .stringType("productId", "507f1f77bcf86cd799439011")
                .integerType("quantity", 2L)
                .closeObject()
                .asArray()
                .closeArray()
                .asBody();
        return builder.expectsToReceive("a reserve stock command")
                .withMetadata(Map.of("eventType", "ReserveStock"))
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Pact(consumer = "product-service", provider = "order-service")
    V4Pact confirmStockReservation(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody().integerType("orderId", 42L);
        return builder.expectsToReceive("a confirm stock reservation command")
                .withMetadata(Map.of("eventType", "ConfirmStockReservation"))
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Pact(consumer = "product-service", provider = "order-service")
    V4Pact releaseStock(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody().integerType("orderId", 42L);
        return builder.expectsToReceive("a release stock command")
                .withMetadata(Map.of("eventType", "ReleaseStock"))
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "reserveStock")
    void aReserveStockCommand_reservesTheItemsAndRepliesStockReserved(
            List<V4Interaction.AsynchronousMessage> messages) {
        Recorder recorder = new Recorder();

        recorder.consume(messages.get(0));

        assertEquals(List.of("reserve:42:507f1f77bcf86cd799439011x2", "reply:reserved:42"), recorder.calls);
    }

    @Test
    @PactTestFor(pactMethod = "confirmStockReservation")
    void aConfirmCommand_confirmsTheReservationAndRepliesStockConfirmed(
            List<V4Interaction.AsynchronousMessage> messages) {
        Recorder recorder = new Recorder();

        recorder.consume(messages.get(0));

        assertEquals(List.of("confirm:42", "reply:confirmed:42"), recorder.calls);
    }

    @Test
    @PactTestFor(pactMethod = "releaseStock")
    void aReleaseCommand_releasesTheReservationAndRepliesStockReleased(
            List<V4Interaction.AsynchronousMessage> messages) {
        Recorder recorder = new Recorder();

        recorder.consume(messages.get(0));

        assertEquals(List.of("release:42", "reply:released:42"), recorder.calls);
    }

    private static final class Recorder {
        private final List<String> calls = new ArrayList<>();

        void consume(V4Interaction.AsynchronousMessage interaction) {
            StockCommandConsumer consumer = new StockCommandConsumer();
            consumer.objectMapper = MAPPER;
            consumer.reservationService = new RecordingReservations(calls);
            consumer.replyProducer = new RecordingReplies(calls);
            ConsumerRecord<String, String> record =
                    new ConsumerRecord<>("outbox.event.OrderCommand", 0, 0L, "42", interaction.contentsAsString());
            interaction
                    .getMetadata()
                    .forEach((name, value) -> record.headers()
                            .add(new RecordHeader(name, String.valueOf(value).getBytes(StandardCharsets.UTF_8))));
            Message<String> message = Message.of(
                    interaction.contentsAsString(),
                    Metadata.of(new IncomingKafkaRecordMetadata<>(record, "stock-commands")));
            consumer.onStockCommand(message).await().indefinitely();
        }
    }

    private static final class RecordingReservations extends StockReservationService {
        private final List<String> calls;

        RecordingReservations(List<String> calls) {
            super(null, null);
            this.calls = calls;
        }

        @Override
        public ReservationOutcome reserve(ReserveStockCommand command) {
            ReserveStockCommand.Item item = command.items().get(0);
            calls.add("reserve:" + command.orderId() + ":" + item.productId() + "x" + item.quantity());
            return new ReservationOutcome.Reserved(command.orderId());
        }

        @Override
        public StockReservation confirm(long orderId) {
            calls.add("confirm:" + orderId);
            return null;
        }

        @Override
        public Optional<StockReservation> release(long orderId) {
            calls.add("release:" + orderId);
            return Optional.empty();
        }
    }

    private static final class RecordingReplies extends StockReplyProducer {
        private final List<String> calls;

        RecordingReplies(List<String> calls) {
            super(MAPPER);
            this.calls = calls;
        }

        @Override
        public void publishStockReserved(long orderId) {
            calls.add("reply:reserved:" + orderId);
        }

        @Override
        public void publishStockConfirmed(long orderId) {
            calls.add("reply:confirmed:" + orderId);
        }

        @Override
        public void publishStockReleased(long orderId) {
            calls.add("reply:released:" + orderId);
        }
    }
}
