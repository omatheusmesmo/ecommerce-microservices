package com.ecommerce.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.jwt.algorithm.SignatureAlgorithm;
import io.smallrye.jwt.build.Jwt;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.jboss.logmanager.ExtLogRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
@WithTestResource(DownstreamServicesStub.class)
class ToolAuditLogTest {

    private static final String LATEST_PROTOCOL_VERSION = "2026-07-28";

    private final List<String> auditLines = new CopyOnWriteArrayList<>();

    private final Handler handler = new Handler() {
        @Override
        public void publish(LogRecord logRecord) {
            auditLines.add(((ExtLogRecord) logRecord).getFormattedMessage());
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    };

    private final Logger auditLogger = Logger.getLogger("mcp.audit");

    @BeforeEach
    void listen() {
        auditLogger.addHandler(handler);
        DownstreamServicesStub.orderBodies().clear();
        DownstreamServicesStub.idempotencyKeys().clear();
    }

    @AfterEach
    void stopListening() {
        auditLogger.removeHandler(handler);
    }

    private static String tokenWithRole(String role) {
        return Jwt.issuer("authentication-service")
                .upn("auditor-" + role.toLowerCase() + "@example.com")
                .groups(role)
                .jws()
                .algorithm(SignatureAlgorithm.ES256)
                .sign();
    }

    private static void callTool(String token, String tool, Map<String, Object> arguments) {
        McpStreamableTestClient client = McpAssured.newStreamableClient()
                .setProtocolVersion(LATEST_PROTOCOL_VERSION)
                .setBearerToken(token)
                .build()
                .connect();
        client.when().toolsCall(tool, arguments, response -> {}).thenAssertResults();
        client.disconnect();
    }

    @Test
    void aToolCall_leavesOneLineWithTheCallerTheToolAndTheOutcome() {
        callTool(tokenWithRole("CUSTOMER"), "get_my_profile", Map.of());

        assertEquals(1, auditLines.size(), auditLines::toString);
        String line = auditLines.get(0);
        assertTrue(line.contains("tool=get_my_profile"), line);
        assertTrue(line.contains("subject=auditor-customer@example.com"), line);
        assertTrue(line.contains("roles=[CUSTOMER]"), line);
        assertTrue(line.contains("outcome=ok"), line);
        assertTrue(line.matches(".*durationMs=\\d+"), line);
    }

    @Test
    void theArgumentsTheResultsAndTheTokenNeverReachTheLog() {
        String token = tokenWithRole("CUSTOMER");
        callTool(
                token,
                "create_order",
                Map.of(
                        "items", List.of(Map.of("productId", DownstreamServicesStub.PRODUCT_ID, "quantity", 1)),
                        "idempotencyKey", "secret-retry-key-77",
                        "customerEmail", "victim@example.com"));

        assertEquals(1, auditLines.size(), auditLines::toString);
        String line = auditLines.get(0);
        assertTrue(line.contains("tool=create_order"), line);
        assertFalse(line.contains("secret-retry-key-77"), line);
        assertFalse(line.contains("victim@example.com"), line);
        assertFalse(line.contains("Rua das Flores"), line);
        assertFalse(line.contains(token), line);
    }

    @Test
    void aCallTheToolRefuses_isLoggedAsRefused() {
        callTool(tokenWithRole("CUSTOMER"), "list_my_orders", Map.of("size", 1000));

        assertEquals(1, auditLines.size(), auditLines::toString);
        assertTrue(auditLines.get(0).contains("outcome=refused"), auditLines.get(0));
    }

    @Test
    void aToolHiddenFromTheCaller_neverRunsSoItLeavesNoLine() {
        McpStreamableTestClient client = McpAssured.newStreamableClient()
                .setProtocolVersion(LATEST_PROTOCOL_VERSION)
                .setBearerToken(tokenWithRole("SELLER"))
                .build()
                .connect();
        client.when()
                .toolsCall("list_orders")
                .withArguments(Map.of())
                .withErrorAssert(error -> assertTrue(error.message().contains("Invalid tool name")))
                .send()
                .thenAssertResults();
        client.disconnect();

        assertTrue(auditLines.isEmpty(), auditLines::toString);
    }
}
