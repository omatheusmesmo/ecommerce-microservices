package com.ecommerce.mcp;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for the product-service and records the Authorization header of every request, so a
 * test can prove the caller's token reached the downstream service.
 */
public class ProductServiceStub implements QuarkusTestResourceLifecycleManager {

    static final String PRODUCT_ID = "665f1c2e9a1b2c3d4e5f6a7b";
    static final String CATEGORY_ID = "665f1c2e9a1b2c3d4e5f6a7c";

    private static final List<String> AUTHORIZATIONS = new CopyOnWriteArrayList<>();

    private static final String PRODUCT_JSON = """
            {"id":"%s","name":"Mechanical Keyboard","description":"Hot-swappable","price":{"amount":215.00,"currency":"BRL"},\
            "categoryId":"%s","active":true,"createdAt":"2026-12-01T10:00:00",\
            "stockLocations":[{"locationId":"DEFAULT","quantityOnHand":10,"quantityReserved":2}],"variants":[]}""".formatted(PRODUCT_ID, CATEGORY_ID);

    private HttpServer server;

    static List<String> authorizations() {
        return AUTHORIZATIONS;
    }

    @Override
    public Map<String, String> start() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/products/active", exchange -> respond(exchange, 200, "[" + PRODUCT_JSON + "]"));
        server.createContext("/products/" + PRODUCT_ID, exchange -> respond(exchange, 200, PRODUCT_JSON));
        server.createContext("/products/", exchange -> respond(exchange, 404, "{\"title\":\"Not Found\"}"));
        server.createContext(
                "/categories",
                exchange -> respond(exchange, 200, "[{\"id\":\"" + CATEGORY_ID + "\",\"name\":\"Peripherals\"}]"));
        server.start();
        return Map.of(
                "quarkus.rest-client.product-service.url",
                "http://localhost:" + server.getAddress().getPort());
    }

    @Override
    public void stop() {
        server.stop(0);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        AUTHORIZATIONS.add(authorization == null ? "" : authorization);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
