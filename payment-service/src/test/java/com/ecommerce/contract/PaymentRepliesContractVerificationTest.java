package com.ecommerce.contract;

import au.com.dius.pact.provider.MessageAndMetadata;
import au.com.dius.pact.provider.PactVerifyProvider;
import au.com.dius.pact.provider.junit5.MessageTestTarget;
import au.com.dius.pact.provider.junit5.PactVerificationContext;
import au.com.dius.pact.provider.junit5.PactVerificationInvocationContextProvider;
import au.com.dius.pact.provider.junitsupport.Consumer;
import au.com.dius.pact.provider.junitsupport.Provider;
import au.com.dius.pact.provider.junitsupport.loader.PactFolder;
import com.ecommerce.entity.OutboxEvent;
import com.ecommerce.entity.PaymentMethod;
import com.ecommerce.outbox.OutboxWriter;
import com.ecommerce.outbox.PaymentEventPublisher;
import com.ecommerce.service.PaymentOutcome;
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
 * Verifies the payment replies this service announces through its outbox against what the
 * order-service reads of them, as recorded in {@code contracts/pacts}. The real
 * {@link PaymentEventPublisher} runs with an outbox writer that keeps what it is asked to
 * write instead of persisting it. The {@code eventId} header comes from a new
 * {@link OutboxEvent}, which is where the Debezium routing takes it from.
 */
@Provider("payment-service")
@Consumer("order-service")
@PactFolder("../contracts/pacts")
class PaymentRepliesContractVerificationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @BeforeEach
    void useThisClassAsTheSourceOfMessages(PactVerificationContext context) {
        context.setTarget(new MessageTestTarget(List.of("com.ecommerce.contract")));
    }

    @TestTemplate
    @ExtendWith(PactVerificationInvocationContextProvider.class)
    void theRepliesMatchWhatTheOrderServiceExpects(PactVerificationContext context) {
        context.verifyInteraction();
    }

    @PactVerifyProvider("a pix payment pending reply")
    MessageAndMetadata pixPaymentPending() {
        return sent(new PaymentOutcome.Pending(
                42L,
                PaymentMethod.PIX,
                "bill_abc123",
                "00020126580014br.gov.bcb.pix",
                "iVBORw0KGgo=",
                null,
                LocalDateTime.of(2026, 1, 15, 10, 30)));
    }

    @PactVerifyProvider("a card payment pending reply")
    MessageAndMetadata cardPaymentPending() {
        return sent(new PaymentOutcome.Pending(
                42L, PaymentMethod.CARD, null, null, null, "token", LocalDateTime.of(2026, 1, 15, 10, 30)));
    }

    @PactVerifyProvider("a payment approved reply")
    MessageAndMetadata paymentApproved() {
        return sent(new PaymentOutcome.Approved(42L, new BigDecimal("129.90"), "BRL"));
    }

    @PactVerifyProvider("a payment declined reply")
    MessageAndMetadata paymentDeclined() {
        return sent(new PaymentOutcome.Declined(42L, "Card declined"));
    }

    private static MessageAndMetadata sent(PaymentOutcome outcome) {
        MessageAndMetadata[] written = new MessageAndMetadata[1];
        OutboxWriter writer = new OutboxWriter(MAPPER) {
            @Override
            public void write(String aggregateType, Long aggregateId, String eventType, Object payload) {
                OutboxEvent event = new OutboxEvent(aggregateType, aggregateId.toString(), eventType, "{}");
                written[0] = new MessageAndMetadata(
                        MAPPER.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8),
                        Map.of("eventType", eventType, "eventId", event.eventId.toString()));
            }
        };
        new PaymentEventPublisher(writer, "https://pay.example.com").publish(outcome);
        return written[0];
    }
}
