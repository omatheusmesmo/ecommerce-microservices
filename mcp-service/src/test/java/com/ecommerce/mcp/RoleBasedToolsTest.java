package com.ecommerce.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.jwt.algorithm.SignatureAlgorithm;
import io.smallrye.jwt.build.Jwt;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
@WithTestResource(DownstreamServicesStub.class)
class RoleBasedToolsTest {

    private static final String LATEST_PROTOCOL_VERSION = "2026-07-28";

    private static final Set<String> CATALOG_AND_ACCOUNT = Set.of(
            "list_products",
            "list_products_by_category",
            "get_product",
            "list_categories",
            "get_my_profile",
            "list_my_addresses");
    private static final Set<String> ORDERS_OF_THE_CALLER =
            Set.of("create_order", "list_my_orders", "get_order", "cancel_order");
    private static final Set<String> CATALOG_MANAGEMENT = Set.of("create_product");
    private static final Set<String> ORDER_MANAGEMENT = Set.of("list_orders", "update_order_status");

    @BeforeEach
    void clearRecordedRequests() {
        DownstreamServicesStub.authorizations().clear();
        DownstreamServicesStub.orderBodies().clear();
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

    private static McpStreamableTestClient clientWithRole(String role) {
        return McpAssured.newStreamableClient()
                .setProtocolVersion(LATEST_PROTOCOL_VERSION)
                .setBearerToken(tokenWithRole(role))
                .build()
                .connect();
    }

    private static Set<String> visibleTools(String role) {
        Set<String> names = new java.util.HashSet<>();
        McpStreamableTestClient client = clientWithRole(role);
        client.when()
                .toolsList(page -> names.addAll(
                        page.tools().stream().map(tool -> tool.name()).collect(Collectors.toSet())))
                .thenAssertResults();
        client.disconnect();
        return names;
    }

    private static Set<String> union(Set<String> first, Set<String> second) {
        Set<String> all = new java.util.HashSet<>(first);
        all.addAll(second);
        return all;
    }

    @Test
    void aCustomerSeesTheCatalogTheAccountAndItsOwnOrders() {
        assertEquals(union(CATALOG_AND_ACCOUNT, ORDERS_OF_THE_CALLER), visibleTools("CUSTOMER"));
    }

    @Test
    void aSellerSeesTheCatalogManagementButNoOrderTool() {
        assertEquals(union(CATALOG_AND_ACCOUNT, CATALOG_MANAGEMENT), visibleTools("SELLER"));
    }

    @Test
    void anAdministratorSeesEveryTool() {
        assertEquals(
                union(union(CATALOG_AND_ACCOUNT, ORDERS_OF_THE_CALLER), union(CATALOG_MANAGEMENT, ORDER_MANAGEMENT)),
                visibleTools("ADMIN"));
    }

    @Test
    void aToolHiddenFromTheCaller_isRefusedWhenCalledByNameAndNothingIsSentDownstream() {
        McpStreamableTestClient client = clientWithRole("SELLER");

        client.when()
                .toolsCall("list_my_orders")
                .withArguments(Map.of())
                .withErrorAssert(error -> assertTrue(error.message().contains("Invalid tool name"), error::message))
                .send()
                .thenAssertResults();

        assertTrue(DownstreamServicesStub.authorizations().isEmpty());
        client.disconnect();
    }

    @Test
    void aCustomerCannotCallTheAdministratorTools() {
        McpStreamableTestClient client = clientWithRole("CUSTOMER");

        client.when()
                .toolsCall("update_order_status")
                .withArguments(Map.of("orderId", 42, "status", "SHIPPED"))
                .withErrorAssert(error -> assertTrue(error.message().contains("Invalid tool name"), error::message))
                .send()
                .thenAssertResults();

        assertTrue(DownstreamServicesStub.adminRequests().isEmpty());
        client.disconnect();
    }

    @Test
    void aCallerWithoutAnyKnownRole_seesNoTool() {
        assertEquals(Set.of(), visibleTools("GUEST"));
    }
}
