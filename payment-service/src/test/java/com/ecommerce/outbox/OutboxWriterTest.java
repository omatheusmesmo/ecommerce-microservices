package com.ecommerce.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.ecommerce.entity.OutboxEvent;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.util.Map;
import org.junit.jupiter.api.Test;

@QuarkusTest
class OutboxWriterTest {

    @Inject
    OutboxWriter outboxWriter;

    @Test
    @TestTransaction
    void write_persistsTheSerializedPayloadKeyedByAggregateId() {
        outboxWriter.write("Payment", 42L, "PaymentApproved", Map.of("orderId", 42));

        OutboxEvent event = OutboxEvent.find("aggregateId", "42").firstResult();

        assertNotNull(event);
        assertEquals("Payment", event.aggregateType);
        assertEquals("PaymentApproved", event.eventType);
        assertEquals("{\"orderId\":42}", event.payload);
    }
}
