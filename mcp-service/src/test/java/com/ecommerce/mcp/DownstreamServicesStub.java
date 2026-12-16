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
 * Stands in for the product-service and the order-service. It records the Authorization header of
 * every request and the body and Idempotency-Key of the orders it receives, so a test can prove
 * what actually reached the downstream services.
 */
public class DownstreamServicesStub implements QuarkusTestResourceLifecycleManager {

    static final String PRODUCT_ID = "665f1c2e9a1b2c3d4e5f6a7b";
    static final String CATEGORY_ID = "665f1c2e9a1b2c3d4e5f6a7c";

    private static final List<String> AUTHORIZATIONS = new CopyOnWriteArrayList<>();

    private static final String PRODUCT_JSON = """
            {"id":"%s","name":"Mechanical Keyboard","description":"Hot-swappable","price":{"amount":215.00,"currency":"BRL"},\
            "categoryId":"%s","active":true,"createdAt":"2026-12-01T10:00:00",\
            "stockLocations":[{"locationId":"DEFAULT","quantityOnHand":10,"quantityReserved":2}],"variants":[]}""".formatted(PRODUCT_ID, CATEGORY_ID);

    private static final String ORDER_JSON = """
            {"id":42,"customerName":"Ana Souza","customerEmail":"ana@example.com","status":"%s",\
            "payment":{"method":"CARD","paymentUrl":"https://pay.example.com/pay/secret-token","expiresAt":"2030-01-01T12:10:00"},\
            "totalAmount":{"amount":430.00,"currency":"BRL"},"shippingCost":{"amount":0,"currency":"BRL"},\
            "items":[{"id":1,"productId":"%s","productName":"Mechanical Keyboard","quantity":2,\
            "unitPrice":{"amount":215.00,"currency":"BRL"},"subtotal":{"amount":430.00,"currency":"BRL"}}]}""";

    private static final String PROFILE_JSON =
            "{\"id\":7,\"email\":\"ana@example.com\",\"fullName\":\"Ana Souza\",\"role\":\"CUSTOMER\",\"active\":true}";
    static final String HOME_AND_WORK = """
            [{"id":1,"label":"Home","street":"Rua das Flores","number":"100","complement":null,"city":"Sao Paulo",\
            "state":"SP","zipCode":"01000-000","country":"Brazil","isDefault":true},\
            {"id":2,"label":"Work","street":"Av. Paulista","number":"1000","complement":"Sala 5","city":"Sao Paulo",\
            "state":"SP","zipCode":"01310-100","country":"Brazil","isDefault":false}]""";
    private static volatile String addressesJson = HOME_AND_WORK;
    private static final List<String> ORDER_BODIES = new CopyOnWriteArrayList<>();
    private static final List<String> QUERIES = new CopyOnWriteArrayList<>();
    private static final List<String> PRODUCT_BODIES = new CopyOnWriteArrayList<>();
    private static final List<String> ADMIN_REQUESTS = new CopyOnWriteArrayList<>();
    private static final List<String> IDEMPOTENCY_KEYS = new CopyOnWriteArrayList<>();

    private HttpServer productServer;
    private HttpServer orderServer;
    private HttpServer authServer;

    static List<String> authorizations() {
        return AUTHORIZATIONS;
    }

    static List<String> orderBodies() {
        return ORDER_BODIES;
    }

    static List<String> productBodies() {
        return PRODUCT_BODIES;
    }

    static List<String> adminRequests() {
        return ADMIN_REQUESTS;
    }

    static List<String> queries() {
        return QUERIES;
    }

    static void savedAddresses(String json) {
        addressesJson = json;
    }

    static void resetSavedAddresses() {
        addressesJson = HOME_AND_WORK;
    }

    static List<String> idempotencyKeys() {
        return IDEMPOTENCY_KEYS;
    }

    @Override
    public Map<String, String> start() {
        try {
            productServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        productServer.createContext("/products/active", exchange -> respond(exchange, 200, "[" + PRODUCT_JSON + "]"));
        productServer.createContext("/products/" + PRODUCT_ID, exchange -> respond(exchange, 200, PRODUCT_JSON));
        productServer.createContext("/products/", exchange -> respond(exchange, 404, "{\"title\":\"Not Found\"}"));
        productServer.createContext("/products", exchange -> {
            PRODUCT_BODIES.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 201, PRODUCT_JSON);
        });
        productServer.createContext(
                "/categories",
                exchange -> respond(exchange, 200, "[{\"id\":\"" + CATEGORY_ID + "\",\"name\":\"Peripherals\"}]"));
        productServer.start();
        startOrderServer();
        startAuthServer();
        return Map.of(
                "quarkus.rest-client.auth-service.url",
                "http://localhost:" + authServer.getAddress().getPort(),
                "quarkus.rest-client.product-service.url",
                "http://localhost:" + productServer.getAddress().getPort(),
                "quarkus.rest-client.order-service.url",
                "http://localhost:" + orderServer.getAddress().getPort());
    }

    @Override
    public void stop() {
        productServer.stop(0);
        orderServer.stop(0);
        authServer.stop(0);
    }

    private void startAuthServer() {
        try {
            authServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        authServer.createContext("/users/profile", exchange -> respond(exchange, 200, PROFILE_JSON));
        authServer.createContext("/users/me/addresses", exchange -> respond(exchange, 200, addressesJson));
        authServer.start();
    }

    private void startOrderServer() {
        try {
            orderServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        orderServer.createContext("/orders/42/cancel", exchange -> respond(exchange, 200, orderJson("CANCELLED")));
        orderServer.createContext("/orders/403/cancel", exchange -> respond(exchange, 403, "{}"));
        orderServer.createContext("/orders/43", exchange -> respond(exchange, 200, pixOrderJson()));
        orderServer.createContext("/orders/42", exchange -> respond(exchange, 200, orderJson("PENDING")));
        orderServer.createContext("/orders/mine", exchange -> {
            QUERIES.add(String.valueOf(exchange.getRequestURI().getQuery()));
            respond(exchange, 200, "[" + orderJson("PENDING") + "]");
        });
        orderServer.createContext("/orders/", exchange -> respond(exchange, 404, "{}"));
        orderServer.createContext("/orders/status/", exchange -> recordAdminListing(exchange));
        orderServer.createContext("/orders/customer/", exchange -> recordAdminListing(exchange));
        orderServer.createContext("/orders/42/status", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            ADMIN_REQUESTS.add(
                    exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " " + body);
            respond(exchange, 200, orderJson("SHIPPED"));
        });
        orderServer.createContext("/orders/409/status", exchange -> respond(exchange, 409, "{}"));
        orderServer.createContext("/orders", exchange -> {
            if ("GET".equals(exchange.getRequestMethod())) {
                recordAdminListing(exchange);
                return;
            }
            ORDER_BODIES.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String key = exchange.getRequestHeaders().getFirst("Idempotency-Key");
            IDEMPOTENCY_KEYS.add(key == null ? "" : key);
            respond(exchange, 201, orderJson("PENDING"));
        });
        orderServer.start();
    }

    private static void recordAdminListing(HttpExchange exchange) throws IOException {
        String query = exchange.getRequestURI().getQuery();
        ADMIN_REQUESTS.add(exchange.getRequestMethod() + " "
                + exchange.getRequestURI().getPath() + (query == null ? "" : "?" + query));
        respond(exchange, 200, "[" + orderJson("PENDING") + "]");
    }

    private static String pixOrderJson() {
        return orderJson("PENDING")
                .replace(
                        "\"method\":\"CARD\",\"paymentUrl\":\"https://pay.example.com/pay/secret-token\"",
                        "\"method\":\"PIX\",\"brCode\":\"00020126-copy-and-paste\",\"qrCodeBase64\":\"data:image/png;base64,AAAA\"");
    }

    private static String orderJson(String status) {
        return ORDER_JSON.formatted(status, PRODUCT_ID);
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
