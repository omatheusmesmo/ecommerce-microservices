package com.ecommerce.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pins the JSON names of the saved address, which the mcp-service reads: a renamed flag would make
 * it lose track of the default address without any error.
 */
class AddressResponseJsonTest {

    @Test
    void theDefaultFlagIsSerializedAsIsDefault() {
        AddressResponse address = new AddressResponse(
                1L,
                "Home",
                "Rua das Flores",
                "100",
                null,
                "Sao Paulo",
                "SP",
                "01000-000",
                "Brazil",
                true,
                LocalDateTime.of(2026, 12, 15, 10, 0));

        JsonNode json = JsonMapper.builder().build().valueToTree(address);

        assertTrue(json.has("isDefault"), json.toString());
        assertEquals(true, json.get("isDefault").asBoolean());
        assertTrue(!json.has("default"), json.toString());
    }
}
