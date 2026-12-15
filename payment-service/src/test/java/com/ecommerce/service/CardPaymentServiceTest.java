package com.ecommerce.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.OutboxEvent;
import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentMethod;
import com.ecommerce.entity.PaymentStatus;
import com.ecommerce.gateway.CardPayment;
import com.ecommerce.gateway.ChargeResult;
import com.ecommerce.gateway.PaymentGateway;
import com.ecommerce.outbox.PaymentEventPublisher;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

@QuarkusTest
class CardPaymentServiceTest {

    private static final AtomicLong ORDER_IDS = new AtomicLong(System.currentTimeMillis() + 5_000_000);
    private static final CardPayment CARD =
            new CardPayment("ctok_1", 1, new CardPayment.Payer("Ana", "ana@example.com", "12345678909", "11999999999"));

    @Inject
    PaymentEventPublisher publisher;

    private SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private PaymentService serviceAnswering(Supplier<ChargeResult> cardAnswer) {
        PaymentGateway gateway = new PaymentGateway() {
            @Override
            public ChargeResult charge(ProcessPaymentCommand command) {
                return new ChargeResult.AwaitingCard();
            }

            @Override
            public ChargeResult chargeCard(long orderId, BigDecimal amount, String currency, CardPayment card) {
                return cardAnswer.get();
            }
        };
        return new PaymentService(publisher, gateway, meters, Duration.ofMinutes(10), 3);
    }

    private Payment startCard(PaymentService service) {
        long orderId = ORDER_IDS.incrementAndGet();
        service.process(new ProcessPaymentCommand(orderId, new BigDecimal("50.00"), "BRL", "CARD"));
        return Payment.findById(orderId);
    }

    private List<String> eventTypesOf(long orderId) {
        return OutboxEvent.<OutboxEvent>list("aggregateId", String.valueOf(orderId)).stream()
                .map(event -> event.eventType)
                .toList();
    }

    @Test
    @TestTransaction
    void aCardOrder_waitsForThePaymentPageAndAnnouncesItsLink() {
        Payment payment = startCard(serviceAnswering(() -> new ChargeResult.Approved()));

        assertEquals(PaymentStatus.PENDING, payment.status);
        assertEquals(PaymentMethod.CARD, payment.method);
        assertNotNull(payment.payToken);
        assertTrue(payment.expiresAt.isAfter(LocalDateTime.now()));
        OutboxEvent event = OutboxEvent.<OutboxEvent>list("aggregateId", String.valueOf(payment.orderId))
                .get(0);
        assertEquals("PaymentPending", event.eventType);
        assertTrue(event.payload.contains("/pay/" + payment.payToken), "the order must receive the link");
        assertTrue(event.payload.contains("\"CARD\""));
    }

    @Test
    @TestTransaction
    void anApprovedCard_approvesThePaymentAndAnnouncesIt() {
        PaymentService service = serviceAnswering(() -> new ChargeResult.Approved());
        Payment payment = startCard(service);

        assertEquals(CardResult.APPROVED, service.payByCard(payment.payToken, CARD));

        assertEquals(PaymentStatus.APPROVED, payment.status);
        assertEquals(List.of("PaymentPending", "PaymentApproved"), eventTypesOf(payment.orderId));
        assertEquals(CardResult.CLOSED, service.payByCard(payment.payToken, CARD));
    }

    @Test
    @TestTransaction
    void aDeclinedCard_leavesThePaymentOpenUntilTheAttemptsRunOut() {
        PaymentService service = serviceAnswering(() -> new ChargeResult.Declined("no"));
        Payment payment = startCard(service);

        assertEquals(CardResult.DECLINED, service.payByCard(payment.payToken, CARD));
        assertEquals(CardResult.DECLINED, service.payByCard(payment.payToken, CARD));
        assertEquals(PaymentStatus.PENDING, payment.status);
        assertEquals(CardResult.DECLINED_FINAL, service.payByCard(payment.payToken, CARD));

        assertEquals(PaymentStatus.DECLINED, payment.status);
        assertEquals(List.of("PaymentPending", "PaymentDeclined"), eventTypesOf(payment.orderId));
        assertEquals(CardResult.CLOSED, service.payByCard(payment.payToken, CARD));
    }

    @Test
    @TestTransaction
    void aGatewayThatFailsWithoutAnswering_closesThePaymentInsteadOfRiskingASecondCharge() {
        PaymentService service = serviceAnswering(() -> {
            throw new IllegalStateException("timeout");
        });
        Payment payment = startCard(service);

        assertEquals(CardResult.UNCERTAIN, service.payByCard(payment.payToken, CARD));

        assertEquals(CardResult.CLOSED, service.payByCard(payment.payToken, CARD));
        assertEquals(PaymentStatus.PENDING, payment.status);
        assertEquals(1.0, meters.counter(PaymentService.UNCERTAIN_METRIC).count());
    }

    @Test
    @TestTransaction
    void aChargeStillPendingAtTheBank_waitsForItsWebhookAndTakesNoSecondCard() {
        PaymentService service = serviceAnswering(() -> new ChargeResult.Pending("card_1", null, null, null));
        Payment payment = startCard(service);

        assertEquals(CardResult.PROCESSING, service.payByCard(payment.payToken, CARD));

        assertEquals("card_1", payment.providerChargeId);
        assertEquals(PaymentStatus.PENDING, payment.status);
        assertEquals(CardResult.CLOSED, service.payByCard(payment.payToken, CARD));
    }

    @Test
    @TestTransaction
    void anUnknownOrExpiredLink_isClosed() {
        PaymentService service = serviceAnswering(() -> new ChargeResult.Approved());
        Payment payment = startCard(service);
        payment.expiresAt = LocalDateTime.now().minusSeconds(1);

        assertEquals(CardResult.CLOSED, service.payByCard(payment.payToken, CARD));
        assertEquals(CardResult.CLOSED, service.payByCard("not-a-token", CARD));
        assertTrue(service.openCardPayment(payment.payToken).isEmpty());
    }
}
