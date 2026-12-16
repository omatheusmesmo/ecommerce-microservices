package com.ecommerce.event;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ecommerce.entity.StockChangedReason;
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
    void productCreated_matchesItsSchema() throws IOException {
        assertConforms(
                "product-created",
                new ProductCreatedEvent("507f1f77bcf86cd799439011", "Mouse", "cat-1", brl("49.90"), 12, AT));
    }

    @Test
    void productUpdated_matchesItsSchema() throws IOException {
        assertConforms(
                "product-updated",
                new ProductUpdatedEvent("507f1f77bcf86cd799439011", "Mouse", "cat-1", brl("49.90"), 12, AT));
    }

    @Test
    void productDeleted_matchesItsSchema() throws IOException {
        assertConforms("product-deleted", new ProductDeletedEvent("507f1f77bcf86cd799439011", "Mouse", AT));
    }

    @Test
    void stockChanged_matchesItsSchemaForEveryReason() throws IOException {
        for (StockChangedReason reason : StockChangedReason.values()) {
            assertConforms(
                    "stock-changed", new StockChangedEvent("507f1f77bcf86cd799439011", "Mouse", 10, 7, reason, AT));
        }
    }

    private static Money brl(String amount) {
        return new Money(new BigDecimal(amount), "BRL");
    }

    @Test
    void aSchemaRejectsAnEventWithAnUnknownField() throws IOException {
        JsonNode event = MAPPER.valueToTree(new ProductDeletedEvent("507f1f77bcf86cd799439011", "Mouse", AT));
        ((ObjectNode) event).put("unexpected", "x");

        assertFalse(validate("product-deleted", event).isEmpty());
    }
}
