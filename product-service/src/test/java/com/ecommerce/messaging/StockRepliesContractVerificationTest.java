package com.ecommerce.messaging;

import au.com.dius.pact.provider.MessageAndMetadata;
import au.com.dius.pact.provider.PactVerifyProvider;
import au.com.dius.pact.provider.junit5.MessageTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import io.smallrye.reactive.messaging.kafka.api.OutgoingKafkaRecordMetadata;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.apache.kafka.common.header.Header;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.reactive.messaging.Message;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies the stock replies this service sends to the order SAGA against what the order-service
 * reads of them, as recorded in {@code contracts/pacts}. The real {@link StockReplyProducer}
 * runs with an emitter that keeps the message, so the payload and the {@code eventId} and
 * {@code eventType} headers checked are the ones that would go to Kafka. It lives in this
 * package because the producer's emitter field is package private.
 */
@Provider("product-service")
@au.com.dius.pact.provider.junitsupport.Consumer("order-service")
@PactFolder("../contracts/pacts")
class StockRepliesContractVerificationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @BeforeEach
    void useThisClassAsTheSourceOfMessages(PactVerificationContext context) {
        context.setTarget(new MessageTestTarget(List.of("com.ecommerce.messaging")));
    }

    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void theRepliesMatchWhatTheOrderServiceExpects(PactVerificationContext context) {
        context.verifyInteraction();
    }

    @PactVerifyProvider("a stock reserved reply")
    MessageAndMetadata stockReserved() {
        return sent(producer -> producer.publishStockReserved(42L));
    }

    @PactVerifyProvider("a stock rejected reply")
    MessageAndMetadata stockRejected() {
        return sent(producer ->
                producer.publishStockRejected(42L, "Insufficient stock for product 507f1f77bcf86cd799439011"));
    }

    @PactVerifyProvider("a stock confirmed reply")
    MessageAndMetadata stockConfirmed() {
        return sent(producer -> producer.publishStockConfirmed(42L));
    }

    @PactVerifyProvider("a stock released reply")
    MessageAndMetadata stockReleased() {
        return sent(producer -> producer.publishStockReleased(42L));
    }

    @SuppressWarnings("unchecked")
    private static MessageAndMetadata sent(Consumer<StockReplyProducer> action) {
        Message<String>[] captured = new Message[1];
        StockReplyProducer producer = new StockReplyProducer(MAPPER);
        producer.emitter = (Emitter<String>) Proxy.newProxyInstance(
                Emitter.class.getClassLoader(), new Class<?>[] {Emitter.class}, (proxy, method, args) -> {
                    if (method.getName().equals("send") && args[0] instanceof Message<?> message) {
                        captured[0] = (Message<String>) message;
                        return method.getReturnType() == CompletableFuture.class
                                ? CompletableFuture.completedFuture(null)
                                : null;
                    }
                    return null;
                });
        action.accept(producer);

        Message<String> message = captured[0];
        Map<String, Object> headers = new HashMap<>();
        for (Header header : message.getMetadata(OutgoingKafkaRecordMetadata.class)
                .orElseThrow()
                .getHeaders()) {
            headers.put(header.key(), new String(header.value(), StandardCharsets.UTF_8));
        }
        return new MessageAndMetadata(message.getPayload().getBytes(StandardCharsets.UTF_8), headers);
    }
}
