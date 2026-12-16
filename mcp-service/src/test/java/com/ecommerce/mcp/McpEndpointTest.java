package com.ecommerce.mcp;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.jwt.algorithm.SignatureAlgorithm;
import io.smallrye.jwt.build.Jwt;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
@WithTestResource(DownstreamServicesStub.class)
class McpEndpointTest {

    private static final String LATEST_PROTOCOL_VERSION = "2026-07-28";
    private static final String LATEST_STATEFUL_PROTOCOL_VERSION = "2025-11-25";

    private final String token = Jwt.issuer("authentication-service")
            .upn("customer@example.com")
            .groups("CUSTOMER")
            .jws()
            .algorithm(SignatureAlgorithm.ES256)
            .sign();

    @BeforeEach
    void clearRecordedRequests() {
        DownstreamServicesStub.authorizations().clear();
        DownstreamServicesStub.orderBodies().clear();
        DownstreamServicesStub.idempotencyKeys().clear();
    }

    private McpStreamableTestClient connectedClient() {
        return McpAssured.newStreamableClient()
                .setProtocolVersion(LATEST_PROTOCOL_VERSION)
                .setBearerToken(token)
                .build()
                .connect();
    }

    @Test
    void serverDiscover_onTheLatestStatelessSpec_describesTheServerAndItsTools() {
        McpStreamableTestClient client = connectedClient();

        assertEquals("mcp-service", client.initResult().serverName());
        assertTrue(client.initResult().capabilities().stream()
                .anyMatch(capability -> capability.name().equals("tools")));
        client.disconnect();
    }

    @Test
    void initialize_onTheLatestStatefulSpec_negotiatesIt() {
        McpStreamableTestClient client =
                McpAssured.newStreamableClient().setBearerToken(token).build().connect();

        assertEquals(LATEST_STATEFUL_PROTOCOL_VERSION, client.initResult().protocolVersion());
        client.disconnect();
    }

    @Test
    void toolsList_exposesTheCatalogTheAccountAndTheOrderTools() {
        McpStreamableTestClient client = connectedClient();

        client.when()
                .toolsList(page -> {
                    Set<String> names =
                            page.tools().stream().map(tool -> tool.name()).collect(Collectors.toSet());
                    assertEquals(
                            Set.of(
                                    "list_products",
                                    "list_products_by_category",
                                    "get_product",
                                    "list_categories",
                                    "get_my_profile",
                                    "list_my_addresses",
                                    "create_order",
                                    "list_my_orders",
                                    "get_order",
                                    "cancel_order"),
                            names);
                })
                .thenAssertResults();
        client.disconnect();
    }

    @Test
    void listProducts_returnsTheCatalogAndForwardsTheCallersToken() {
        McpStreamableTestClient client = connectedClient();

        client.when()
                .toolsCall("list_products", Map.of("page", 0, "size", 10), response -> {
                    assertFalse(response.isError());
                    String body = ((TextContent) response.content().get(0)).text();
                    assertTrue(body.contains(DownstreamServicesStub.PRODUCT_ID));
                    assertTrue(body.contains("Mechanical Keyboard"));
                })
                .thenAssertResults();

        assertEquals(List.of("Bearer " + token), DownstreamServicesStub.authorizations());
        client.disconnect();
    }

    @Test
    void listProducts_withAPageSizeOutsideTheLimits_isRejectedWithoutCallingTheProductService() {
        McpStreamableTestClient client = connectedClient();

        client.when()
                .toolsCall("list_products", Map.of("size", 1000), response -> {
                    assertTrue(response.isError());
                    assertEquals(
                            "The size must be from 1 to 100",
                            ((TextContent) response.content().get(0)).text());
                })
                .thenAssertResults();

        assertTrue(DownstreamServicesStub.authorizations().isEmpty());
        client.disconnect();
    }

    @Test
    void getProduct_whenTheProductDoesNotExist_reportsAToolErrorInsteadOfFailingTheProtocol() {
        McpStreamableTestClient client = connectedClient();

        client.when()
                .toolsCall("get_product", Map.of("productId", "000000000000000000000000"), response -> {
                    assertTrue(response.isError());
                    assertEquals(
                            "The product was not found",
                            ((TextContent) response.content().get(0)).text());
                })
                .thenAssertResults();
        client.disconnect();
    }

    @Test
    void mcpEndpoint_withoutAToken_isRejected() {
        given().contentType("application/json")
                .accept("application/json, text/event-stream")
                .body("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}")
                .when()
                .post("/mcp")
                .then()
                .statusCode(401);
    }
}
