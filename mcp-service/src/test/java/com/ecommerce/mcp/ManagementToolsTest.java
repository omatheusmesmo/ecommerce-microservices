package com.ecommerce.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.jwt.algorithm.SignatureAlgorithm;
import io.smallrye.jwt.build.Jwt;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
@WithTestResource(DownstreamServicesStub.class)
class ManagementToolsTest {

    private static final String LATEST_PROTOCOL_VERSION = "2026-07-28";

    @BeforeEach
    void clearRecordedRequests() {
        DownstreamServicesStub.authorizations().clear();
        DownstreamServicesStub.productBodies().clear();
        DownstreamServicesStub.adminRequests().clear();
    }

    private static String tokenWithRole(String role) {
        return Jwt.issuer("authentication-service")
                .upn(role.toLowerCase() + "@example.com")
                .groups(role)
                .jws()
                .algorithm(SignatureAlgorithm.ES256)
                .sign();
    }

    private static void callTool(
            String role, String tool, Map<String, Object> arguments, Consumer<ToolResponse> check) {
        callToolWithToken(tokenWithRole(role), tool, arguments, check);
    }

    private static void callToolWithToken(
            String token, String tool, Map<String, Object> arguments, Consumer<ToolResponse> check) {
        McpStreamableTestClient client = McpAssured.newStreamableClient()
                .setProtocolVersion(LATEST_PROTOCOL_VERSION)
                .setBearerToken(token)
                .build()
                .connect();
        client.when().toolsCall(tool, arguments, check).thenAssertResults();
        client.disconnect();
    }

    private static String text(ToolResponse response) {
        return ((TextContent) response.content().get(0)).text();
    }

    private static Map<String, Object> product(Object... overrides) {
        Map<String, Object> arguments = new HashMap<>(Map.of(
                "name",
                "Mechanical Keyboard",
                "price",
                349.9,
                "stock",
                12,
                "categoryId",
                DownstreamServicesStub.CATEGORY_ID));
        for (int i = 0; i < overrides.length; i += 2) {
            arguments.put((String) overrides[i], overrides[i + 1]);
        }
        return arguments;
    }

    @Test
    void createProduct_sendsTheProductWithItsStockAtTheDefaultLocation() {
        callTool("SELLER", "create_product", product("description", "Hot swappable"), response -> {
            assertFalse(response.isError(), () -> text(response));
            assertTrue(text(response).contains(DownstreamServicesStub.PRODUCT_ID), () -> text(response));
        });

        String sent = DownstreamServicesStub.productBodies().get(0);
        assertTrue(sent.contains("\"name\":\"Mechanical Keyboard\""), sent);
        assertTrue(sent.contains("\"currency\":\"BRL\""), sent);
        assertTrue(sent.contains("\"locationId\":\"DEFAULT\""), sent);
        assertTrue(sent.contains("\"quantityOnHand\":12"), sent);
        assertTrue(sent.contains("\"quantityReserved\":0"), sent);
        assertTrue(sent.contains("\"categoryId\":\"" + DownstreamServicesStub.CATEGORY_ID + "\""), sent);
    }

    @Test
    void createProduct_withAPriceOfZeroOrANegativeStock_isRejectedWithoutCallingTheProductService() {
        callTool("ADMIN", "create_product", product("price", 0), response -> {
            assertTrue(response.isError());
            assertEquals("The price must be greater than zero", text(response));
        });
        callTool("ADMIN", "create_product", product("stock", -1), response -> {
            assertTrue(response.isError());
            assertEquals("The stock cannot be negative", text(response));
        });
        assertTrue(DownstreamServicesStub.productBodies().isEmpty());
    }

    @Test
    void listOrders_withoutFilters_asksForTheFirstPageOfEveryOrder() {
        callTool("ADMIN", "list_orders", Map.of(), response -> {
            assertFalse(response.isError(), () -> text(response));
            assertTrue(text(response).contains("\"id\":42"), () -> text(response));
        });

        assertEquals(List.of("GET /orders?page=0&size=20"), DownstreamServicesStub.adminRequests());
    }

    @Test
    void listOrders_byStatus_normalizesTheStatusAndPages() {
        callTool(
                "ADMIN",
                "list_orders",
                Map.of("status", "shipped", "page", 2, "size", 5),
                response -> assertFalse(response.isError(), () -> text(response)));

        assertEquals(List.of("GET /orders/status/SHIPPED?page=2&size=5"), DownstreamServicesStub.adminRequests());
    }

    @Test
    void listOrders_byCustomer_filtersOnTheEmail() {
        callTool(
                "ADMIN",
                "list_orders",
                Map.of("customerEmail", "ana@example.com"),
                response -> assertFalse(response.isError(), () -> text(response)));

        assertEquals(
                List.of("GET /orders/customer/ana@example.com?page=0&size=20"), DownstreamServicesStub.adminRequests());
    }

    @Test
    void listOrders_withBothFiltersAnUnknownStatusOrAHugePage_isRejectedBeforeAnyCall() {
        callTool("ADMIN", "list_orders", Map.of("status", "PENDING", "customerEmail", "a@example.com"), response -> {
            assertTrue(response.isError());
            assertEquals("Filter by status or by customerEmail, not both", text(response));
        });
        callTool("ADMIN", "list_orders", Map.of("status", "LOST"), response -> {
            assertTrue(response.isError());
            assertTrue(text(response).startsWith("The status must be one of"), () -> text(response));
        });
        callTool("ADMIN", "list_orders", Map.of("size", 1000), response -> {
            assertTrue(response.isError());
            assertEquals("The size must be from 1 to 100", text(response));
        });
        assertTrue(DownstreamServicesStub.adminRequests().isEmpty());
    }

    @Test
    void updateOrderStatus_sendsTheNewStatusAndForwardsTheAdministratorToken() {
        String token = tokenWithRole("ADMIN");
        callToolWithToken(token, "update_order_status", Map.of("orderId", 42, "status", "SHIPPED"), response -> {
            assertFalse(response.isError(), () -> text(response));
            assertTrue(text(response).contains("SHIPPED"), () -> text(response));
        });

        assertEquals(List.of("PUT /orders/42/status {\"status\":\"SHIPPED\"}"), DownstreamServicesStub.adminRequests());
        assertEquals(List.of("Bearer " + token), DownstreamServicesStub.authorizations());
    }

    @Test
    void updateOrderStatus_whenTheOrderCannotMakeTheTransition_reportsAToolError() {
        callTool("ADMIN", "update_order_status", Map.of("orderId", 409, "status", "PENDING"), response -> {
            assertTrue(response.isError());
            assertEquals("The order is in a state that does not allow this", text(response));
        });
    }

    @Test
    void updateOrderStatus_withAnUnknownStatus_isRejectedBeforeAnyCall() {
        callTool("ADMIN", "update_order_status", Map.of("orderId", 42, "status", "LOST"), response -> {
            assertTrue(response.isError());
            assertTrue(text(response).startsWith("The status must be one of"), () -> text(response));
        });
        assertTrue(DownstreamServicesStub.adminRequests().isEmpty());
    }
}
