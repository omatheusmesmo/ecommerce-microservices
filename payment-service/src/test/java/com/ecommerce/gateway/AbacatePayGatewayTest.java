package com.ecommerce.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.gateway.abacatepay.AbacatePayClient;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.ws.rs.WebApplicationException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
@WithTestResource(AbacatePayStub.class)
class AbacatePayGatewayTest {

    @RestClient
    AbacatePayClient client;

    private AbacatePayGateway gateway;

    @BeforeEach
    void setUp() {
        AbacatePayStub.reset();
        gateway = new AbacatePayGateway(client, "abc_dev_key", Duration.ofMinutes(10), Clock.systemDefaultZone());
    }

    private ProcessPaymentCommand command(String amount, String currency) {
        return new ProcessPaymentCommand(77L, amount == null ? null : new BigDecimal(amount), currency);
    }

    @Test
    void charge_createsAPixInCentsWithTheOrderAsExternalIdAndReturnsItPending() {
        ChargeResult result = gateway.charge(command("215.50", "BRL"));

        ChargeResult.Pending pending = assertInstanceOf(ChargeResult.Pending.class, result);
        assertEquals("pix_char_abc123", pending.chargeId());
        assertEquals("00020126-copy-and-paste", pending.brCode());
        assertEquals("data:image/png;base64,AAAA", pending.qrCodeBase64());
        assertEquals(1, AbacatePayStub.bodies().size());
        String sent = AbacatePayStub.bodies().get(0);
        assertTrue(sent.contains("\"method\":\"PIX\""), sent);
        assertTrue(sent.contains("\"amount\":21550"), sent);
        assertTrue(sent.contains("\"expiresIn\":600"), sent);
        assertTrue(sent.contains("\"externalId\":\"77\""), sent);
        assertEquals("Bearer abc_dev_key", AbacatePayStub.authorizations().get(0));
    }

    @Test
    void charge_keepsTheExpiryAbacatePayReportsInTheLocalZone() {
        ChargeResult.Pending pending =
                assertInstanceOf(ChargeResult.Pending.class, gateway.charge(command("10.00", "BRL")));

        LocalDateTime expected = java.time.OffsetDateTime.parse("2030-01-01T12:10:00.000Z")
                .atZoneSameInstant(ZoneId.systemDefault())
                .toLocalDateTime();
        assertEquals(expected, pending.expiresAt());
    }

    @Test
    void charge_whenAbacatePayRefusesWith400_isADeclineNotAnError() {
        AbacatePayStub.answer(400, "{\"error\":\"Invalid amount\",\"success\":false}");

        ChargeResult result = gateway.charge(command("10.00", "BRL"));

        assertEquals(new ChargeResult.Declined("The payment gateway refused the charge"), result);
    }

    @Test
    void charge_whenTheKeyIsRejectedOrTheGatewayFails_throwsInsteadOfDecliningTheCustomer() {
        AbacatePayStub.answer(401, "{\"error\":\"Unauthorized\"}");
        assertThrows(WebApplicationException.class, () -> gateway.charge(command("10.00", "BRL")));

        AbacatePayStub.answer(503, "{}");
        assertThrows(WebApplicationException.class, () -> gateway.charge(command("10.00", "BRL")));
    }

    @Test
    void charge_declinesWhatAbacatePayCouldNotChargeWithoutCallingIt() {
        assertEquals(new ChargeResult.Declined("Only BRL is supported"), gateway.charge(command("10.00", "USD")));
        assertEquals(
                new ChargeResult.Declined("Amount below the minimum of R$ 1.00"),
                gateway.charge(command("0.99", "BRL")));
        assertEquals(new ChargeResult.Declined("Invalid amount or currency"), gateway.charge(command("10.005", "BRL")));
        assertEquals(new ChargeResult.Declined("Invalid amount or currency"), gateway.charge(command(null, "BRL")));
        assertEquals(0, AbacatePayStub.bodies().size());
    }

    @Test
    void statusChecker_readsTheChargeBackWithTheKeyAndTheChargeId() {
        AbacatePayStub.checkedStatus("EXPIRED");

        String status =
                new AbacatePayStatusChecker(client, java.util.Optional.of("abc_dev_key")).statusOf("pix_char_abc123");

        assertEquals("EXPIRED", status);
        assertEquals("id=pix_char_abc123", AbacatePayStub.bodies().get(0));
        assertEquals("Bearer abc_dev_key", AbacatePayStub.authorizations().get(0));
    }

    @Test
    void statusChecker_withoutAKey_throws() {
        assertThrows(
                IllegalStateException.class,
                () -> new AbacatePayStatusChecker(client, java.util.Optional.empty()).statusOf("pix_char_abc123"));
    }

    @Test
    void charge_whenTheAnswerHasNoCharge_throws() {
        AbacatePayStub.answer(200, "{\"data\":null,\"error\":null}");

        assertThrows(IllegalStateException.class, () -> gateway.charge(command("10.00", "BRL")));
    }

    private static final CardPayment CARD = new CardPayment(
            "ctok_abc", 3, new CardPayment.Payer("Ana", "ana@example.com", "12345678909", "11999999999"));

    private static String cardCharge(String status) {
        return "{\"data\":{\"id\":\"card_1\",\"status\":\"" + status
                + "\",\"devMode\":true},\"error\":null,\"success\":true}";
    }

    @Test
    void charge_forACardOrderCreatesNothingAndAwaitsTheCardOnThePaymentPage() {
        ChargeResult result = gateway.charge(new ProcessPaymentCommand(77L, new BigDecimal("50.00"), "BRL", "CARD"));

        assertInstanceOf(ChargeResult.AwaitingCard.class, result);
        assertTrue(AbacatePayStub.bodies().isEmpty());
    }

    @Test
    void chargeCard_sendsTheTokenThePayerAndTheInstallmentsAndApprovesWhatTheBankApproved() {
        AbacatePayStub.answer(200, cardCharge("APPROVED"));

        ChargeResult result = gateway.chargeCard(77L, new BigDecimal("50.00"), "BRL", CARD);

        assertInstanceOf(ChargeResult.Approved.class, result);
        String sent = AbacatePayStub.bodies().get(0);
        assertTrue(sent.contains("\"method\":\"CARD\""), sent);
        assertTrue(sent.contains("\"amount\":5000"), sent);
        assertTrue(sent.contains("\"token\":\"ctok_abc\""), sent);
        assertTrue(sent.contains("\"installmentCount\":3"), sent);
        assertTrue(sent.contains("\"taxId\":\"12345678909\""), sent);
        assertTrue(sent.contains("\"orderId\":\"77\""), sent);
    }

    @Test
    void chargeCard_aChargeThatIsStillPendingAtTheBankWaitsForItsWebhook() {
        AbacatePayStub.answer(200, cardCharge("PENDING"));

        ChargeResult.Pending pending = assertInstanceOf(
                ChargeResult.Pending.class, gateway.chargeCard(77L, new BigDecimal("50.00"), "BRL", CARD));

        assertEquals("card_1", pending.chargeId());
    }

    @Test
    void chargeCard_aRefusalOrARejectedPayerIsADeclineTheCustomerCanRetry() {
        AbacatePayStub.answer(400, "{\"data\":null,\"success\":false,\"error\":\"refused\"}");
        assertInstanceOf(ChargeResult.Declined.class, gateway.chargeCard(77L, new BigDecimal("50.00"), "BRL", CARD));

        AbacatePayStub.answer(422, "{\"data\":null,\"success\":false,\"error\":\"taxId is invalid\"}");
        assertInstanceOf(ChargeResult.Declined.class, gateway.chargeCard(77L, new BigDecimal("50.00"), "BRL", CARD));
    }

    @Test
    void chargeCard_aServerErrorIsThrownBecauseItDoesNotSayWhetherTheCardWasCharged() {
        AbacatePayStub.answer(502, "{}");

        assertThrows(
                WebApplicationException.class, () -> gateway.chargeCard(77L, new BigDecimal("50.00"), "BRL", CARD));
    }

    @Test
    void chargeCard_anAmountOrCurrencyItCannotCharge_isDeclinedWithoutCallingAbacatePay() {
        assertInstanceOf(ChargeResult.Declined.class, gateway.chargeCard(77L, new BigDecimal("50.00"), "USD", CARD));
        assertInstanceOf(ChargeResult.Declined.class, gateway.chargeCard(77L, new BigDecimal("50.005"), "BRL", CARD));
        assertTrue(AbacatePayStub.bodies().isEmpty());
    }
}
