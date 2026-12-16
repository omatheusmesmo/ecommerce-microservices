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
import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.PaymentMethod;
import com.ecommerce.service.PaymentOutcome;
import com.ecommerce.service.PaymentService;
import io.smallrye.reactive.messaging.kafka.api.IncomingKafkaRecordMetadata;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.eclipse.microprofile.reactive.messaging.Metadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the payment-service expects of the payment commands the order-service sends through the
 * outbox: the payload and the {@code eventType} header that selects the handler. The pact is
 * written to {@code contracts/pacts} and verified against the order-service in its build.
 */
@ExtendWith(PactConsumerTestExt.class)
@PactTestFor(providerName = "order-service", providerType = ProviderType.ASYNCH, pactVersion = PactSpecVersion.V4)
class PaymentCommandsContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Pact(consumer = "payment-service", provider = "order-service")
    V4Pact processPayment(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody()
                .integerType("orderId", 42L)
                .decimalType("amount", 129.9)
                .stringType("currency", "BRL")
                .stringMatcher("method", "PIX|CARD", "CARD");
        return builder.expectsToReceive("a process payment command")
                .withMetadata(metadata -> metadata.add("eventType", "ProcessPayment"))
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Pact(consumer = "payment-service", provider = "order-service")
    V4Pact cancelPayment(MessagePactBuilder builder) {
        PactDslJsonBody body = new PactDslJsonBody().integerType("orderId", 42L);
        return builder.expectsToReceive("a cancel payment command")
                .withMetadata(metadata -> metadata.add("eventType", "CancelPayment"))
                .withContent(body)
                .toPact(V4Pact.class);
    }

    @Test
    @PactTestFor(pactMethod = "processPayment")
    void aProcessPaymentCommand_chargesTheOrderWithTheMethodItNames(List<V4Interaction.AsynchronousMessage> messages) {
        List<ProcessPaymentCommand> processed = new ArrayList<>();
        PaymentCommandConsumer consumer = new PaymentCommandConsumer(
                new PaymentService(null, null, null, Duration.ZERO, 0) {
                    @Override
                    public PaymentOutcome process(ProcessPaymentCommand command) {
                        processed.add(command);
                        return null;
                    }
                },
                MAPPER);

        consume(consumer, messages.get(0));

        assertEquals(1, processed.size());
        ProcessPaymentCommand command = processed.get(0);
        assertEquals(42L, command.orderId());
        assertEquals(0, new BigDecimal("129.9").compareTo(command.amount()));
        assertEquals("BRL", command.currency());
        assertEquals(PaymentMethod.CARD, command.paymentMethod());
    }

    @Test
    @PactTestFor(pactMethod = "cancelPayment")
    void aCancelPaymentCommand_cancelsThePaymentOfTheOrder(List<V4Interaction.AsynchronousMessage> messages) {
        List<Long> cancelled = new ArrayList<>();
        PaymentCommandConsumer consumer = new PaymentCommandConsumer(
                new PaymentService(null, null, null, Duration.ZERO, 0) {
                    @Override
                    public void cancel(long orderId) {
                        cancelled.add(orderId);
                    }
                },
                MAPPER);

        consume(consumer, messages.get(0));

        assertEquals(List.of(42L), cancelled);
    }

    private static void consume(PaymentCommandConsumer consumer, V4Interaction.AsynchronousMessage interaction) {
        ConsumerRecord<String, String> record =
                new ConsumerRecord<>("outbox.event.OrderCommand", 0, 0L, "42", interaction.contentsAsString());
        interaction
                .getMetadata()
                .forEach((name, value) -> record.headers()
                        .add(new RecordHeader(name, String.valueOf(value).getBytes(StandardCharsets.UTF_8))));
        Message<String> message = Message.of(
                interaction.contentsAsString(),
                Metadata.of(new IncomingKafkaRecordMetadata<>(record, "payment-commands")));
        consumer.onPaymentCommand(message).await().indefinitely();
    }
}
