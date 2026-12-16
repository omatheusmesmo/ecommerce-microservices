package com.ecommerce.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.jwt.algorithm.SignatureAlgorithm;
import io.smallrye.jwt.build.Jwt;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
@WithTestResource(DownstreamServicesStub.class)
class OrderToolsTest {

    private static final Map<String, Object> SHIPPING_ADDRESS = Map.of(
            "street", "Rua das Flores",
            "number", "100",
            "city", "Sao Paulo",
            "state", "SP",
            "zipCode", "01000-000",
            "country", "Brazil");

    private final String token = Jwt.issuer("authentication-service")
            .upn("ana@example.com")
            .groups("CUSTOMER")
            .jws()
            .algorithm(SignatureAlgorithm.ES256)
            .sign();

    @BeforeEach
    void clearRecordedRequests() {
        DownstreamServicesStub.authorizations().clear();
        DownstreamServicesStub.orderBodies().clear();
        DownstreamServicesStub.idempotencyKeys().clear();
        DownstreamServicesStub.queries().clear();
        DownstreamServicesStub.resetSavedAddresses();
    }

    private void callTool(String tool, Map<String, Object> arguments, Consumer<ToolResponse> assertion) {
        McpStreamableTestClient client = McpAssured.newStreamableClient()
                .setProtocolVersion("2026-07-28")
                .setBearerToken(token)
                .build()
                .connect();
        client.when().toolsCall(tool, arguments, assertion).thenAssertResults();
        client.disconnect();
    }

    private static String text(ToolResponse response) {
        return ((TextContent) response.content().get(0)).text();
    }

    private static String allText(ToolResponse response) {
        return response.content().stream()
                .map(content -> ((TextContent) content).text())
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static Map<String, Object> orderArguments(String productId, int quantity) {
        return Map.of(
                "items",
                List.of(Map.of("productId", productId, "quantity", quantity)),
                "idempotencyKey",
                "retry-safe-key-1");
    }

    @Test
    void createOrder_readsTheNameAndPriceFromTheCatalogAndForwardsTheKeyAndTheToken() {
        callTool("create_order", orderArguments(DownstreamServicesStub.PRODUCT_ID, 2), response -> {
            assertTrue(!response.isError(), () -> text(response));
            assertTrue(text(response).contains("\"id\":42"));
            assertTrue(text(response).contains("PENDING"));
        });

        String sentToTheOrderService = DownstreamServicesStub.orderBodies().get(0);
        assertTrue(sentToTheOrderService.contains("\"productName\":\"Mechanical Keyboard\""), sentToTheOrderService);
        assertTrue(sentToTheOrderService.contains("215.00"), sentToTheOrderService);
        assertTrue(sentToTheOrderService.contains("\"quantity\":2"), sentToTheOrderService);
        assertEquals(List.of("retry-safe-key-1"), DownstreamServicesStub.idempotencyKeys());
        assertEquals(
                List.of("Bearer " + token, "Bearer " + token, "Bearer " + token, "Bearer " + token),
                DownstreamServicesStub.authorizations());
    }

    @Test
    void createOrder_withAnUnknownProduct_failsBeforeAnythingIsSentToTheOrderService() {
        callTool("create_order", orderArguments("000000000000000000000000", 1), response -> {
            assertTrue(response.isError());
            assertEquals("Product 000000000000000000000000 was not found", text(response));
        });

        assertTrue(DownstreamServicesStub.orderBodies().isEmpty());
    }

    @Test
    void createOrder_withAQuantityBelowOne_isRejectedWithoutCallingDownstream() {
        callTool("create_order", orderArguments(DownstreamServicesStub.PRODUCT_ID, 0), response -> {
            assertTrue(response.isError());
            assertTrue(text(response).contains("must be at least 1"));
        });

        assertTrue(DownstreamServicesStub.authorizations().isEmpty());
    }

    @Test
    void getOrder_returnsTheOrderWithItsStatus() {
        callTool("get_order", Map.of("orderId", 42), response -> {
            assertTrue(!response.isError(), () -> text(response));
            assertTrue(text(response).contains("PENDING"));
        });
    }

    @Test
    void getOrder_whileWaitingForAPix_returnsTheCodeTheCustomerPaysWith() {
        callTool("get_order", Map.of("orderId", 43), response -> {
            assertTrue(text(response).contains("00020126-copy-and-paste"), () -> text(response));
        });
    }

    @Test
    void getOrder_whileWaitingForACard_returnsTheLinkOfThePaymentPage() {
        callTool("get_order", Map.of("orderId", 42), response -> {
            assertTrue(text(response).contains("https://pay.example.com/pay/secret-token"), () -> text(response));
        });
    }

    @Test
    void createOrder_forwardsTheChosenPaymentMethodAndRejectsAnUnknownOne() {
        Map<String, Object> card = new java.util.HashMap<>(orderArguments(DownstreamServicesStub.PRODUCT_ID, 1));
        card.put("paymentMethod", "CARD");
        callTool("create_order", card, response -> {
            assertTrue(!response.isError(), () -> text(response));
            assertTrue(DownstreamServicesStub.orderBodies().get(0).contains("\"paymentMethod\":\"CARD\""));
        });

        Map<String, Object> unknown = new java.util.HashMap<>(orderArguments(DownstreamServicesStub.PRODUCT_ID, 1));
        unknown.put("paymentMethod", "BITCOIN");
        callTool("create_order", unknown, response -> assertTrue(response.isError()));
    }

    @Test
    void getOrder_whenTheOrderDoesNotExist_reportsAToolError() {
        callTool("get_order", Map.of("orderId", 7), response -> {
            assertTrue(response.isError());
            assertEquals("The order was not found", text(response));
        });
    }

    @Test
    void cancelOrder_cancelsThroughTheOrderService() {
        callTool("cancel_order", Map.of("orderId", 42), response -> {
            assertTrue(!response.isError(), () -> text(response));
            assertTrue(text(response).contains("CANCELLED"));
        });
    }

    @Test
    void cancelOrder_whenTheOrderServiceForbidsIt_reportsThatTheCallerIsNotAllowed() {
        callTool("cancel_order", Map.of("orderId", 403), response -> {
            assertTrue(response.isError());
            assertEquals("The caller is not allowed to do this on The order", text(response));
        });
    }

    @Test
    void createOrder_takesTheCustomerFromTheProfileAndIgnoresWhatTheAssistantTriesToPass() {
        Map<String, Object> arguments = new java.util.HashMap<>(orderArguments(DownstreamServicesStub.PRODUCT_ID, 1));
        arguments.put("customerName", "Mallory");
        arguments.put("customerEmail", "victim@example.com");
        callTool("create_order", arguments, response -> assertTrue(!response.isError(), () -> text(response)));

        String sent = DownstreamServicesStub.orderBodies().get(0);
        assertTrue(sent.contains("\"customerName\":\"Ana Souza\""), sent);
        assertTrue(sent.contains("\"customerEmail\":\"ana@example.com\""), sent);
        assertTrue(!sent.contains("victim") && !sent.contains("Mallory"), sent);
    }

    @Test
    void createOrder_withoutAnAddress_shipsToTheDefaultSavedAddress() {
        callTool("create_order", orderArguments(DownstreamServicesStub.PRODUCT_ID, 1), response -> {
            assertTrue(!response.isError(), () -> text(response));
        });

        String sent = DownstreamServicesStub.orderBodies().get(0);
        assertTrue(sent.contains("\"street\":\"Rua das Flores\""), sent);
        assertTrue(!sent.contains("Home"), sent);
    }

    @Test
    void createOrder_withAnAddressId_shipsToThatSavedAddress() {
        Map<String, Object> arguments = new java.util.HashMap<>(orderArguments(DownstreamServicesStub.PRODUCT_ID, 1));
        arguments.put("addressId", 2);
        callTool("create_order", arguments, response -> assertTrue(!response.isError(), () -> text(response)));

        String sent = DownstreamServicesStub.orderBodies().get(0);
        assertTrue(sent.contains("\"street\":\"Av. Paulista\""), sent);
        assertTrue(sent.contains("\"complement\":\"Sala 5\""), sent);
    }

    @Test
    void createOrder_withAnAddressIdThatIsNotTheCallers_isRejectedBeforeTheOrderIsSent() {
        Map<String, Object> arguments = new java.util.HashMap<>(orderArguments(DownstreamServicesStub.PRODUCT_ID, 1));
        arguments.put("addressId", 99);
        callTool("create_order", arguments, response -> {
            assertTrue(response.isError());
            assertEquals("Address 99 was not found", text(response));
        });
        assertTrue(DownstreamServicesStub.orderBodies().isEmpty());
    }

    @Test
    void createOrder_withNoDefaultAndNoAddress_asksForOne() {
        DownstreamServicesStub.savedAddresses("[]");
        callTool("create_order", orderArguments(DownstreamServicesStub.PRODUCT_ID, 1), response -> {
            assertTrue(response.isError());
            assertTrue(text(response).contains("no default saved address"), () -> text(response));
        });
        assertTrue(DownstreamServicesStub.orderBodies().isEmpty());
    }

    @Test
    void createOrder_withAOneOffAddress_doesNotReadTheSavedOnes() {
        Map<String, Object> arguments = new java.util.HashMap<>(orderArguments(DownstreamServicesStub.PRODUCT_ID, 1));
        arguments.put("shippingAddress", SHIPPING_ADDRESS);
        callTool("create_order", arguments, response -> assertTrue(!response.isError(), () -> text(response)));

        assertTrue(DownstreamServicesStub.orderBodies().get(0).contains("\"zipCode\":\"01000-000\""));
    }

    @Test
    void createOrder_withBothAnAddressIdAndAnAddress_isAmbiguous() {
        Map<String, Object> arguments = new java.util.HashMap<>(orderArguments(DownstreamServicesStub.PRODUCT_ID, 1));
        arguments.put("addressId", 1);
        arguments.put("shippingAddress", SHIPPING_ADDRESS);
        callTool("create_order", arguments, response -> {
            assertTrue(response.isError());
            assertEquals("Give either addressId or shippingAddress, not both", text(response));
        });
        assertTrue(DownstreamServicesStub.orderBodies().isEmpty());
    }

    @Test
    void listMyOrders_asksTheOrderServiceForTheCallersPage() {
        callTool("list_my_orders", Map.of("page", 1, "size", 5), response -> {
            assertTrue(!response.isError(), () -> text(response));
            assertTrue(text(response).contains("\"id\":42"), () -> text(response));
        });
        assertEquals(List.of("page=1&size=5"), DownstreamServicesStub.queries());
    }

    @Test
    void listMyOrders_withASizeOverTheLimit_isRejectedWithoutCallingDownstream() {
        callTool("list_my_orders", Map.of("size", 101), response -> {
            assertTrue(response.isError());
            assertEquals("The size must be from 1 to 100", text(response));
        });
        assertTrue(DownstreamServicesStub.queries().isEmpty());
    }

    @Test
    void getMyProfile_returnsTheNameTheEmailAndTheRole() {
        callTool("get_my_profile", Map.of(), response -> {
            assertTrue(!response.isError(), () -> text(response));
            assertTrue(
                    text(response).contains("Ana Souza") && text(response).contains("CUSTOMER"), () -> text(response));
        });
    }

    @Test
    void listMyAddresses_returnsTheSavedAddressesWithTheirIds() {
        callTool("list_my_addresses", Map.of(), response -> {
            assertTrue(!response.isError(), () -> text(response));
            assertTrue(
                    allText(response).contains("\"id\":2") && allText(response).contains("Work"),
                    () -> allText(response));
        });
    }
}
