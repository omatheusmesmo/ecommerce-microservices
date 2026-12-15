package com.ecommerce.webhook;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ecommerce.entity.OutboxEvent;
import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentStatus;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(NoSchedulerProfile.class)
class AbacatePayWebhookResourceTest {

    private static final String SECRET = "test-webhook-secret";
    private static final String SIGNATURE_KEY = "test-signature-key";
    private static final AtomicLong ORDER_IDS = new AtomicLong(System.currentTimeMillis() * 10);

    @jakarta.inject.Inject
    io.micrometer.core.instrument.MeterRegistry meterRegistry;

    private String sign(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SIGNATURE_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    private String completed(String eventId, String chargeId) {
        return """
                {"id":"%s","event":"transparent.completed","apiVersion":2,"devMode":true,\
                "data":{"transparent":{"id":"%s","status":"PAID"}}}""".formatted(eventId, chargeId);
    }

    private long pendingPayment(String chargeId, PaymentStatus status) {
        long orderId = ORDER_IDS.incrementAndGet();
        QuarkusTransaction.requiringNew().run(() -> {
            Payment payment = Payment.pending(
                    orderId,
                    new BigDecimal("50.00"),
                    "BRL",
                    chargeId,
                    "code",
                    "qr",
                    LocalDateTime.now().plusMinutes(10));
            payment.status = status;
            payment.persist();
        });
        return orderId;
    }

    private ValidatableResponse post(String body, String secret, String signature) {
        var request = given().contentType(ContentType.JSON).body(body);
        if (secret != null) {
            request.header("X-Webhook-Secret", secret);
        }
        if (signature != null) {
            request.header("X-Webhook-Signature", signature);
        }
        return request.when().post("/webhooks/abacatepay").then();
    }

    private double paidAfterDeclineCount() {
        return meterRegistry.counter("payment.paid.after.decline").count();
    }

    private PaymentStatus statusOf(long orderId) {
        return QuarkusTransaction.requiringNew().call(() -> Payment.<Payment>findById(orderId).status);
    }

    private List<String> eventTypesOf(long orderId) {
        return QuarkusTransaction.requiringNew()
                .call(() -> OutboxEvent.<OutboxEvent>list("aggregateId", String.valueOf(orderId)).stream()
                        .map(event -> event.eventType)
                        .toList());
    }

    @Test
    void completed_withAValidSecretAndSignature_approvesThePaymentAndAnnouncesIt() throws Exception {
        String chargeId = "pix_char_" + UUID.randomUUID();
        long orderId = pendingPayment(chargeId, PaymentStatus.PENDING);
        String body = completed("log_" + UUID.randomUUID(), chargeId);

        post(body, SECRET, sign(body)).statusCode(200);

        assertEquals(PaymentStatus.APPROVED, statusOf(orderId));
        assertEquals(List.of("PaymentApproved"), eventTypesOf(orderId));
    }

    @Test
    void completed_withTheSecretInTheQueryString_isAccepted() throws Exception {
        String chargeId = "pix_char_" + UUID.randomUUID();
        long orderId = pendingPayment(chargeId, PaymentStatus.PENDING);
        String body = completed("log_" + UUID.randomUUID(), chargeId);

        given().contentType(ContentType.JSON)
                .queryParam("webhookSecret", SECRET)
                .header("X-Webhook-Signature", sign(body))
                .body(body)
                .when()
                .post("/webhooks/abacatepay")
                .then()
                .statusCode(200);

        assertEquals(PaymentStatus.APPROVED, statusOf(orderId));
    }

    @Test
    void redelivery_ofTheSameEvent_announcesTheApprovalOnce() throws Exception {
        String chargeId = "pix_char_" + UUID.randomUUID();
        long orderId = pendingPayment(chargeId, PaymentStatus.PENDING);
        String body = completed("log_" + UUID.randomUUID(), chargeId);

        post(body, SECRET, sign(body)).statusCode(200);
        post(body, SECRET, sign(body)).statusCode(200);

        assertEquals(List.of("PaymentApproved"), eventTypesOf(orderId));
    }

    @Test
    void wrongSecret_orWrongSignature_orNoHeaders_areRejectedAndChangeNothing() throws Exception {
        String chargeId = "pix_char_" + UUID.randomUUID();
        long orderId = pendingPayment(chargeId, PaymentStatus.PENDING);
        String body = completed("log_" + UUID.randomUUID(), chargeId);

        post(body, "another-secret", sign(body)).statusCode(401);
        post(body, SECRET, sign(body + " ")).statusCode(401);
        post(body, SECRET, null).statusCode(401);
        post(body, null, sign(body)).statusCode(401);

        assertEquals(PaymentStatus.PENDING, statusOf(orderId));
        assertEquals(List.of(), eventTypesOf(orderId));
    }

    @Test
    void completed_forAnUnknownCharge_isAcknowledgedSoItIsNotRetried() throws Exception {
        String body = completed("log_" + UUID.randomUUID(), "pix_char_unknown_" + UUID.randomUUID());

        post(body, SECRET, sign(body)).statusCode(200);
    }

    @Test
    void completed_forAPaymentAlreadyDeclined_doesNotApproveItAgain() throws Exception {
        String chargeId = "pix_char_" + UUID.randomUUID();
        long orderId = pendingPayment(chargeId, PaymentStatus.DECLINED);
        double before = paidAfterDeclineCount();
        String body = completed("log_" + UUID.randomUUID(), chargeId);

        post(body, SECRET, sign(body)).statusCode(200);

        assertEquals(PaymentStatus.DECLINED, statusOf(orderId));
        assertEquals(List.of(), eventTypesOf(orderId));
        assertEquals(before + 1, paidAfterDeclineCount());
    }

    @Test
    void otherEvents_areAcknowledgedAndIgnored() throws Exception {
        String chargeId = "pix_char_" + UUID.randomUUID();
        long orderId = pendingPayment(chargeId, PaymentStatus.PENDING);
        String body = """
                {"id":"log_%s","event":"transparent.refunded","apiVersion":2,\
                "data":{"transparent":{"id":"%s","status":"REFUNDED"}}}""".formatted(UUID.randomUUID(), chargeId);

        post(body, SECRET, sign(body)).statusCode(200);

        assertEquals(PaymentStatus.PENDING, statusOf(orderId));
    }
}
