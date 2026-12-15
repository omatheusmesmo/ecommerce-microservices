package com.ecommerce.gateway;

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
 * Stands in for the AbacatePay API. It answers the next create-charge call with the status and body
 * a test sets, and records the Authorization header and body of every call it receives.
 */
public class AbacatePayStub implements QuarkusTestResourceLifecycleManager {

    static final String CHARGE_JSON = """
            {"data":{"id":"pix_char_abc123","status":"PENDING","devMode":true,"brCode":"00020126-copy-and-paste",\
            "brCodeBase64":"data:image/png;base64,AAAA","expiresAt":"2030-01-01T12:10:00.000Z"},"error":null,"success":true}""";

    private static final List<String> AUTHORIZATIONS = new CopyOnWriteArrayList<>();
    private static final List<String> BODIES = new CopyOnWriteArrayList<>();
    private static volatile int status = 200;
    private static volatile String body = CHARGE_JSON;
    private static volatile String checkedStatus = "PAID";

    private HttpServer server;

    static void answer(int nextStatus, String nextBody) {
        status = nextStatus;
        body = nextBody;
    }

    static void checkedStatus(String status) {
        checkedStatus = status;
    }

    static void reset() {
        checkedStatus = "PAID";
        answer(200, CHARGE_JSON);
        AUTHORIZATIONS.clear();
        BODIES.clear();
    }

    static List<String> authorizations() {
        return AUTHORIZATIONS;
    }

    static List<String> bodies() {
        return BODIES;
    }

    @Override
    public Map<String, String> start() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/v2/transparents/create", this::handle);
        server.createContext("/v2/transparents/check", this::check);
        server.start();
        return Map.of(
                "quarkus.rest-client.abacatepay.url",
                "http://localhost:" + server.getAddress().getPort());
    }

    private void check(HttpExchange exchange) throws IOException {
        AUTHORIZATIONS.add(exchange.getRequestHeaders().getFirst("Authorization"));
        BODIES.add(exchange.getRequestURI().getQuery());
        byte[] response = ("{\"data\":{\"id\":\"pix_char_abc123\",\"status\":\"" + checkedStatus
                        + "\",\"expiresAt\":\"2030-01-01T12:10:00.000Z\"},\"error\":null,\"success\":true}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }

    private void handle(HttpExchange exchange) throws IOException {
        AUTHORIZATIONS.add(exchange.getRequestHeaders().getFirst("Authorization"));
        BODIES.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }

    @Override
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }
}
