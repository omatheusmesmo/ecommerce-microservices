package com.ecommerce.payment;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.Payment;
import com.ecommerce.service.PaymentService;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(CardGatewayProfile.class)
class CardPaymentResourceTest {

    private static final AtomicLong ORDER_IDS = new AtomicLong(System.currentTimeMillis() + 7_000_000);

    @Inject
    PaymentService paymentService;

    private String cardOrder(String amount) {
        long orderId = ORDER_IDS.incrementAndGet();
        return QuarkusTransaction.requiringNew().call(() -> {
            paymentService.process(new ProcessPaymentCommand(orderId, new BigDecimal(amount), "BRL", "CARD"));
            return Payment.<Payment>findById(orderId).payToken;
        });
    }

    private static String body(String cardToken, int installments) {
        return """
                {"cardToken":"%s","installments":%d,"payer":{"name":"Ana Souza","email":"ana@example.com",\
                "taxId":"123.456.789-09","cellphone":"(11) 99999-9999"}}""".formatted(cardToken, installments);
    }

    @Test
    void thePage_isServedWithoutReferrersCachingOrInlineScripts() {
        given().get("/pay/" + cardOrder("50.00"))
                .then()
                .statusCode(200)
                .header("Referrer-Policy", "no-referrer")
                .header("Cache-Control", "no-store")
                .header("Content-Security-Policy", containsString("frame-ancestors 'none'"))
                .header(
                        "Content-Security-Policy-Report-Only",
                        containsString("script-src 'self' https://abacatepay.com"))
                .body(containsString("abacatepay.js"))
                .body(not(containsString("<script>")));
    }

    @Test
    void info_givesTheTotalAndThePublicKeyOfAnOpenPayment() {
        given().get("/pay/" + cardOrder("50.00") + "/info")
                .then()
                .statusCode(200)
                .body("amountInCents", equalTo(5000))
                .body("publicKey", equalTo("pk_test_public"))
                .body("maxInstallments", equalTo(5));
    }

    @Test
    void anUnknownLink_isNotFound() {
        given().get("/pay/unknown/info").then().statusCode(404);
        given().contentType(ContentType.JSON)
                .body(body("ctok_ok", 1))
                .post("/pay/unknown/card")
                .then()
                .statusCode(404);
    }

    @Test
    void payingWithAGoodCard_approvesAndTheLinkStopsWorking() {
        String token = cardOrder("50.00");

        given().contentType(ContentType.JSON)
                .body(body("ctok_ok", 1))
                .post("/pay/" + token + "/card")
                .then()
                .statusCode(200)
                .body("status", equalTo("APPROVED"));

        given().get("/pay/" + token + "/info").then().statusCode(404);
    }

    @Test
    void aRefusedCard_canBeFollowedByAnotherUntilTheAttemptsRunOut() {
        String token = cardOrder("50.00");

        for (int attempt = 1; attempt <= 2; attempt++) {
            given().contentType(ContentType.JSON)
                    .body(body("ctok_no", 1))
                    .post("/pay/" + token + "/card")
                    .then()
                    .body("status", equalTo("DECLINED"));
        }
        given().contentType(ContentType.JSON)
                .body(body("ctok_no", 1))
                .post("/pay/" + token + "/card")
                .then()
                .body("status", equalTo("DECLINED_FINAL"));
        given().contentType(ContentType.JSON)
                .body(body("ctok_ok", 1))
                .post("/pay/" + token + "/card")
                .then()
                .statusCode(404);
    }

    @Test
    void aGatewayThatFails_isReportedUncertainAndAcceptsNoSecondCard() {
        String token = cardOrder("50.00");

        given().contentType(ContentType.JSON)
                .body(body("ctok_boom", 1))
                .post("/pay/" + token + "/card")
                .then()
                .body("status", equalTo("UNCERTAIN"));
        given().contentType(ContentType.JSON)
                .body(body("ctok_ok", 1))
                .post("/pay/" + token + "/card")
                .then()
                .statusCode(404);
    }

    @Test
    void installmentsBelowTenReaisEach_areRejectedBeforeAnyCharge() {
        given().contentType(ContentType.JSON)
                .body(body("ctok_ok", 6))
                .post("/pay/" + cardOrder("50.00") + "/card")
                .then()
                .statusCode(400)
                .body("status", equalTo("INSTALLMENT_TOO_SMALL"));
    }

    @Test
    void aMalformedRequest_isRejectedAtTheBoundary() {
        String token = cardOrder("50.00");

        given().contentType(ContentType.JSON)
                .body(body("not-a-card-token", 1))
                .post("/pay/" + token + "/card")
                .then()
                .statusCode(400);
        given().contentType(ContentType.JSON)
                .body(body("ctok_ok", 13))
                .post("/pay/" + token + "/card")
                .then()
                .statusCode(400);
    }
}
