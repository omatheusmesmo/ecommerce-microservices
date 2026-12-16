package com.ecommerce.event;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ecommerce.entity.OrderStatus;
import com.ecommerce.valueobject.Money;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks that the events this service publishes still match the JSON Schemas in {@code schemas/events}.
 *
 * <p>Each event is serialized with Jackson and validated against its schema, so adding, renaming or retyping a
 * field without updating the schema fails here. The schemas are the contract the consumers rely on.
 */
class EventSchemaTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final SchemaRegistry REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 15, 22, 47, 47, 123456000);

    private static List<Error> validate(String schemaName, JsonNode event) throws IOException {
        try (InputStream in = Files.newInputStream(Path.of("..", "schemas", "events", schemaName + ".schema.json"))) {
            Schema schema = REGISTRY.getSchema(in);
            return schema.validate(event);
        }
    }

    private static void assertConforms(String schemaName, Object event) throws IOException {
        List<Error> errors = validate(schemaName, MAPPER.valueToTree(event));
        assertTrue(errors.isEmpty(), () -> schemaName + " does not match: " + errors);
    }

    @Test
    void orderCreated_matchesItsSchema() throws IOException {
        OrderItemEvent item = new OrderItemEvent("507f1f77bcf86cd799439011", "Mouse", 2, brl("49.90"), brl("99.80"));
        assertConforms(
                "order-created",
                new OrderCreatedEvent(
                        42L,
                        "Ana Souza",
                        "ana@example.com",
                        OrderStatus.PENDING.name(),
                        brl("109.80"),
                        brl("10.00"),
                        List.of(item),
                        AT));
    }

    @Test
    void orderStatusChanged_matchesItsSchemaForEveryStatus() throws IOException {
        for (OrderStatus status : OrderStatus.values()) {
            assertConforms(
                    "order-status-changed",
                    new OrderStatusChangedEvent(42L, OrderStatus.PENDING, status, "ana@example.com", AT));
        }
    }

    private static Money brl(String amount) {
        return new Money(new BigDecimal(amount), "BRL");
    }

    @Test
    void aSchemaRejectsAnEventWithAnUnknownField() throws IOException {
        JsonNode event = MAPPER.valueToTree(
                new OrderStatusChangedEvent(42L, OrderStatus.PENDING, OrderStatus.CONFIRMED, "ana@example.com", AT));
        ((ObjectNode) event).put("unexpected", "x");

        assertFalse(validate("order-status-changed", event).isEmpty());
    }
}
