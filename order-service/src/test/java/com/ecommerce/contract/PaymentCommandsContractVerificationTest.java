package com.ecommerce.contract;

import au.com.dius.pact.provider.MessageAndMetadata;
import au.com.dius.pact.provider.PactVerifyProvider;
import au.com.dius.pact.provider.junit5.MessageTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import com.ecommerce.entity.Order;
import com.ecommerce.entity.PaymentMethod;
import com.ecommerce.outbox.OrderCommandPublisher;
import com.ecommerce.outbox.OutboxWriter;
import com.ecommerce.valueobject.Money;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies the payment commands this service sends through the outbox against what the
 * payment-service expects of them, as recorded in {@code contracts/pacts}. The real
 * {@link OrderCommandPublisher} runs with an outbox writer that keeps what it was asked to
 * write instead of persisting it, and the {@code eventType} is the one the publisher chose.
 */
@Provider("order-service")
@au.com.dius.pact.provider.junitsupport.Consumer("payment-service")
@PactFolder("../contracts/pacts")
class PaymentCommandsContractVerificationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @BeforeEach
    void useThisClassAsTheSourceOfMessages(PactVerificationContext context) {
        context.setTarget(new MessageTestTarget(List.of("com.ecommerce.contract")));
    }

    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void theCommandsMatchWhatThePaymentServiceExpects(PactVerificationContext context) {
        context.verifyInteraction();
    }

    @PactVerifyProvider("a process payment command")
    MessageAndMetadata processPayment() {
        Order order = new Order();
        order.id = 42L;
        order.totalAmount = new Money(new BigDecimal("129.90"), "BRL");
        order.paymentMethod = PaymentMethod.CARD;
        return sent(publisher -> publisher.processPayment(order));
    }

    @PactVerifyProvider("a cancel payment command")
    MessageAndMetadata cancelPayment() {
        return sent(publisher -> publisher.cancelPayment(42L));
    }

    private static MessageAndMetadata sent(Consumer<OrderCommandPublisher> action) {
        MessageAndMetadata[] written = new MessageAndMetadata[1];
        OutboxWriter writer = new OutboxWriter(MAPPER) {
            @Override
            public void write(String aggregateType, Long aggregateId, String eventType, Object payload) {
                written[0] = new MessageAndMetadata(
                        MAPPER.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8),
                        Map.of("eventType", eventType));
            }
        };
        action.accept(new OrderCommandPublisher(writer));
        return written[0];
    }
}
