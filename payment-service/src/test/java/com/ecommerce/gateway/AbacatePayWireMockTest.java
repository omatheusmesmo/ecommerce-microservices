package com.ecommerce.gateway;

import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.OutboxEvent;
import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentStatus;
import com.ecommerce.service.PaymentService;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.arc.Arc;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Drives the real {@link AbacatePayGateway} over HTTP against WireMock, which answers as the
 * documented AbacatePay API does (the stubs are in {@code src/test/resources/mappings}). A payment
 * is opened through the service, paid through the card endpoint or the signed webhook, and judged
 * by its status, its outbox events and what AbacatePay was asked. The stubs follow the
 * documentation, so this proves the service agrees with the documented contract, not with the
 * live API.
 */
@QuarkusTest
@TestProfile(AbacatePayWireMockProfile.class)
@ConnectWireMock(restClient = "abacatepay")
class AbacatePayWireMockTest {

    private static final String CREATE = "/v2/transparents/create";
    private static final String SECRET = "test-webhook-secret";
    private static final String SIGNATURE_KEY = "test-signature-key";
    private static final AtomicLong ORDER_IDS = new AtomicLong(System.currentTimeMillis() + 9_000_000);

    WireMock wiremock;

    @BeforeEach
    void clearTheJournal() {
        wiremock.resetRequests();
    }

    private long open(String method) {
        long orderId = ORDER_IDS.incrementAndGet();
        QuarkusTransaction.requiringNew()
                .run(() -> Arc.container()
                        .instance(PaymentService.class)
                        .get()
                        .process(new ProcessPaymentCommand(orderId, new BigDecimal("215.00"), "BRL", method)));
        return orderId;
    }

    private Payment payment(long orderId) {
        return QuarkusTransaction.requiringNew().call(() -> Payment.<Payment>findById(orderId));
    }

    private List<String> eventsOf(long orderId) {
        return QuarkusTransaction.requiringNew()
                .call(() ->
                        OutboxEvent.<OutboxEvent>list("aggregateId = ?1 order by id", String.valueOf(orderId)).stream()
                                .map(event -> event.eventType)
                                .toList());
    }

    private ValidatableResponse payByCard(long orderId, String cardToken) {
        return given().contentType(ContentType.JSON)
                .body("""
                        {"cardToken":"%s","installments":1,"payer":{"name":"Ana Souza","email":"ana@example.com",\
                        "taxId":"529.982.247-25","cellphone":"+55 11 99999-9999"}}""".formatted(cardToken))
                .when()
                .post("/pay/" + payment(orderId).payToken + "/card")
                .then();
    }

    private String sign(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SIGNATURE_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    private ValidatableResponse webhook(String body, String signature) {
        return given().contentType(ContentType.JSON)
                .header("X-Webhook-Secret", SECRET)
                .header("X-Webhook-Signature", signature)
                .body(body)
                .when()
                .post("/webhooks/abacatepay")
                .then();
    }

    private String completed(String chargeId, String metadata) {
        return """
                {"id":"evt_%s","event":"transparent.completed","apiVersion":2,"devMode":true,\
                "data":{"transparent":{"id":"%s","status":"PAID","metadata":%s}}}""".formatted(UUID.randomUUID(), chargeId, metadata);
    }

    private RequestPatternBuilder createFor(String method) {
        return postRequestedFor(urlPathEqualTo(CREATE))
                .withHeader("Authorization", WireMock.equalTo("Bearer abc_dev_e2e"))
                .withRequestBody(matchingJsonPath("$[?(@.method == '" + method + "')]"));
    }

    private RequestPatternBuilder cardCreate(String cardToken) {
        return postRequestedFor(urlPathEqualTo(CREATE))
                .withRequestBody(matchingJsonPath("$.data[?(@.token == '" + cardToken + "')]"));
    }

    @Test
    void pix_isRequestedAsDocumentedAndAnnouncedWithItsBrCode() {
        long orderId = open("PIX");

        Payment payment = payment(orderId);
        assertEquals(PaymentStatus.PENDING, payment.status);
        assertEquals("00020126-wiremock-" + orderId, payment.brCode);
        assertTrue(payment.providerChargeId.startsWith("pix_char_"));
        assertEquals(List.of("PaymentPending"), eventsOf(orderId));
        wiremock.verifyThat(
                1,
                createFor("PIX")
                        .withRequestBody(matchingJsonPath("$.data[?(@.amount == 21500)]"))
                        .withRequestBody(matchingJsonPath("$.data[?(@.expiresIn == 600)]"))
                        .withRequestBody(matchingJsonPath("$.data[?(@.externalId == '" + orderId + "')]")));
    }

    @Test
    void pixWebhook_settlesTheChargeOnceAndForgedOnesChangeNothing() throws Exception {
        long orderId = open("PIX");
        String body = completed(payment(orderId).providerChargeId, "{}");

        webhook(body, "forged").statusCode(401);
        assertEquals(PaymentStatus.PENDING, payment(orderId).status);

        webhook(body, sign(body)).statusCode(200);
        webhook(body, sign(body)).statusCode(200);

        assertEquals(PaymentStatus.APPROVED, payment(orderId).status);
        assertEquals(List.of("PaymentPending", "PaymentApproved"), eventsOf(orderId));
    }

    @Test
    void card_isChargedWithTheTokenThePayerAndTheOrderIdAsMetadata() {
        long orderId = open("CARD");

        payByCard(orderId, "ctok_approved").statusCode(200).body("status", equalTo("APPROVED"));

        assertEquals(PaymentStatus.APPROVED, payment(orderId).status);
        assertEquals(List.of("PaymentPending", "PaymentApproved"), eventsOf(orderId));
        wiremock.verifyThat(
                1,
                createFor("CARD")
                        .withRequestBody(matchingJsonPath("$.data[?(@.amount == 21500)]"))
                        .withRequestBody(matchingJsonPath("$.data[?(@.installmentCount == 1)]"))
                        .withRequestBody(matchingJsonPath("$.data.customer[?(@.taxId == '529.982.247-25')]"))
                        .withRequestBody(matchingJsonPath("$.data.metadata[?(@.orderId == '" + orderId + "')]")));
    }

    @Test
    void card_refusedOrRejectedPayer_letsTheCustomerTryAnotherCard() {
        long orderId = open("CARD");

        payByCard(orderId, "ctok_declined").statusCode(200).body("status", equalTo("DECLINED"));
        payByCard(orderId, "ctok_invalid").statusCode(200).body("status", equalTo("DECLINED"));
        assertEquals(PaymentStatus.PENDING, payment(orderId).status);

        payByCard(orderId, "ctok_approved").statusCode(200).body("status", equalTo("APPROVED"));
        assertEquals(PaymentStatus.APPROVED, payment(orderId).status);
    }

    @Test
    void card_refusedThreeTimes_declinesThePaymentAndAnnouncesIt() {
        long orderId = open("CARD");

        payByCard(orderId, "ctok_declined").body("status", equalTo("DECLINED"));
        payByCard(orderId, "ctok_declined").body("status", equalTo("DECLINED"));
        payByCard(orderId, "ctok_declined").body("status", equalTo("DECLINED_FINAL"));

        assertEquals(PaymentStatus.DECLINED, payment(orderId).status);
        assertEquals(List.of("PaymentPending", "PaymentDeclined"), eventsOf(orderId));
        payByCard(orderId, "ctok_approved").statusCode(404);
        wiremock.verifyThat(0, cardCreate("ctok_approved"));
    }

    @Test
    void card_waitingForTheBank_isSettledByTheWebhookThatCarriesTheOrderId() throws Exception {
        long orderId = open("CARD");

        payByCard(orderId, "ctok_pending").statusCode(200).body("status", equalTo("PROCESSING"));
        assertEquals(PaymentStatus.PENDING, payment(orderId).status);
        assertEquals("card_pending_" + orderId, payment(orderId).providerChargeId);

        String body = completed("card_pending_" + orderId, "{\"orderId\":\"" + orderId + "\"}");
        webhook(body, sign(body)).statusCode(200);

        assertEquals(PaymentStatus.APPROVED, payment(orderId).status);
        assertEquals(List.of("PaymentPending", "PaymentApproved"), eventsOf(orderId));
    }

    @Test
    void card_whenTheGatewayTimesOut_isUncertainAndNeverChargedTwice() {
        long orderId = open("CARD");

        payByCard(orderId, "ctok_timeout").statusCode(200).body("status", equalTo("UNCERTAIN"));

        assertEquals(PaymentStatus.PENDING, payment(orderId).status);
        assertEquals(List.of("PaymentPending"), eventsOf(orderId));
        payByCard(orderId, "ctok_approved").statusCode(404);
        wiremock.verifyThat(0, cardCreate("ctok_approved"));
    }
}
