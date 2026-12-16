package com.ecommerce.event;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ecommerce.entity.ActionType;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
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
    void tokenUrl_matchesItsSchemaForEveryAction() throws IOException {
        for (ActionType action : ActionType.values()) {
            assertConforms(
                    "token-url",
                    new TokenUrlEvent(7L, "ana@example.com", action, "https://shop.example.com/activate?token=abc"));
        }
    }

    @Test
    void tokenConfirmation_matchesItsSchemaForEveryAction() throws IOException {
        for (ActionType action : ActionType.values()) {
            assertConforms("token-confirmation", new TokenConfirmationEvent(7L, "ana@example.com", action));
        }
    }

    @Test
    void aSchemaRejectsAnEventWithAnUnknownField() throws IOException {
        JsonNode event = MAPPER.valueToTree(new TokenConfirmationEvent(7L, "ana@example.com", ActionType.ACTIVATE));
        ((ObjectNode) event).put("unexpected", "x");

        assertFalse(validate("token-confirmation", event).isEmpty());
    }
}
