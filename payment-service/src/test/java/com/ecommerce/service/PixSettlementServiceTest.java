package com.ecommerce.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.OutboxEvent;
import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentMethod;
import com.ecommerce.entity.PaymentStatus;
import com.ecommerce.gateway.ChargeResult;
import com.ecommerce.gateway.PaymentGateway;
import com.ecommerce.gateway.PixStatusChecker;
import com.ecommerce.outbox.PaymentEventPublisher;
import com.ecommerce.webhook.NoSchedulerProfile;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

@QuarkusTest
@TestProfile(NoSchedulerProfile.class)
class PixSettlementServiceTest {

    private static final AtomicLong ORDER_IDS = new AtomicLong(System.currentTimeMillis() * 100);

    @Inject
    PaymentEventPublisher publisher;

    private PixSettlementService settlementSeeing(PixStatusChecker checker) {
        return new PixSettlementService(publisher, checker, new SimpleMeterRegistry(), Duration.ofMinutes(2));
    }

    private List<String> eventTypesOf(long orderId) {
        return QuarkusTransaction.requiringNew()
                .call(() -> OutboxEvent.<OutboxEvent>list("aggregateId", String.valueOf(orderId)).stream()
                        .map(event -> event.eventType)
                        .toList());
    }

    private PaymentStatus statusOf(long orderId) {
        return QuarkusTransaction.requiringNew().call(() -> Payment.<Payment>findById(orderId).status);
    }

    private PaymentService serviceWith(PaymentGateway gateway) {
        return new PaymentService(publisher, gateway, new SimpleMeterRegistry(), Duration.ofMinutes(10), 3);
    }

    private long committedPending(LocalDateTime expiresAt) {
        long orderId = ORDER_IDS.incrementAndGet();
        QuarkusTransaction.requiringNew()
                .run(() -> Payment.pending(
                                orderId, new BigDecimal("50.00"), "BRL", "pix_char_" + orderId, "code", "qr", expiresAt)
                        .persist());
        return orderId;
    }

    @Test
    @TestTransaction
    void process_whenTheGatewayAnswersPending_recordsThePixAndAnnouncesItPending() {
        long orderId = ORDER_IDS.incrementAndGet();
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(10);
        PaymentService service =
                serviceWith(command -> new ChargeResult.Pending("pix_char_1", "00020126", "data:image/png", expiresAt));

        PaymentOutcome outcome = service.process(new ProcessPaymentCommand(orderId, new BigDecimal("50.00"), "BRL"));

        assertEquals(
                new PaymentOutcome.Pending(
                        orderId, PaymentMethod.PIX, "pix_char_1", "00020126", "data:image/png", null, expiresAt),
                outcome);
        Payment payment = Payment.findById(orderId);
        assertEquals(PaymentStatus.PENDING, payment.status);
        assertEquals("pix_char_1", payment.providerChargeId);
        assertEquals(
                List.of("PaymentPending"),
                OutboxEvent.<OutboxEvent>list("aggregateId", String.valueOf(orderId)).stream()
                        .map(event -> event.eventType)
                        .toList());
    }

    @Test
    @TestTransaction
    void process_repeatedWhilePending_announcesTheSamePixWithoutChargingAgain() {
        long orderId = ORDER_IDS.incrementAndGet();
        int[] calls = {0};
        PaymentService service = serviceWith(command -> {
            calls[0]++;
            return new ChargeResult.Pending(
                    "pix_char_2", "code", "qr", LocalDateTime.now().plusMinutes(10));
        });
        ProcessPaymentCommand command = new ProcessPaymentCommand(orderId, new BigDecimal("50.00"), "BRL");

        service.process(command);
        PaymentOutcome second = service.process(command);

        assertEquals(1, calls[0]);
        assertInstanceOf(PaymentOutcome.Pending.class, second);
    }

    @Test
    void expireOverdue_declinesAPixAbacatePayDoesNotConsiderPaid() {
        long orderId = committedPending(LocalDateTime.now().minusMinutes(5));

        int settled = settlementSeeing(chargeId -> "EXPIRED").expireOverdue();

        assertEquals(1, settled);
        assertEquals(PaymentStatus.DECLINED, statusOf(orderId));
        assertEquals(List.of("PaymentDeclined"), eventTypesOf(orderId));
    }

    @Test
    void expireOverdue_approvesAPixThatWasPaidWhoseWebhookNeverArrived() {
        long orderId = committedPending(LocalDateTime.now().minusMinutes(5));

        settlementSeeing(chargeId -> "PAID").expireOverdue();

        assertEquals(PaymentStatus.APPROVED, statusOf(orderId));
        assertEquals(List.of("PaymentApproved"), eventTypesOf(orderId));
    }

    @Test
    void expireOverdue_whenAbacatePayCannotBeReached_leavesThePaymentPendingForTheNextRun() {
        long orderId = committedPending(LocalDateTime.now().minusMinutes(5));

        int settled = settlementSeeing(chargeId -> {
                    throw new IllegalStateException("AbacatePay is down");
                })
                .expireOverdue();

        assertEquals(0, settled);
        assertEquals(PaymentStatus.PENDING, statusOf(orderId));
        assertEquals(List.of(), eventTypesOf(orderId));
    }

    @Test
    void expireOverdue_doesNotAskAboutAPixInsideTheGrace() {
        long orderId = committedPending(LocalDateTime.now().minusSeconds(30));
        List<String> asked = new ArrayList<>();

        settlementSeeing(chargeId -> {
                    asked.add(chargeId);
                    return "EXPIRED";
                })
                .expireOverdue();

        assertEquals(PaymentStatus.PENDING, statusOf(orderId));
        assertEquals(false, asked.contains("pix_char_" + orderId));
    }

    @Test
    @TestTransaction
    void expireOverdue_aCardNeverEnteredIsDeclinedWithoutAskingTheGateway() {
        long orderId = ORDER_IDS.incrementAndGet();
        QuarkusTransaction.requiringNew()
                .run(() -> Payment.awaitingCard(
                                orderId,
                                new BigDecimal("50.00"),
                                "BRL",
                                "tok" + orderId,
                                LocalDateTime.now().minusHours(1))
                        .persist());
        PixSettlementService settlement = new PixSettlementService(
                publisher,
                chargeId -> {
                    throw new AssertionError("a card that was never charged has nothing to check");
                },
                new SimpleMeterRegistry(),
                Duration.ofMinutes(2));

        settlement.expireOverdue();

        assertEquals(PaymentStatus.DECLINED, statusOf(orderId));
        assertEquals(List.of("PaymentDeclined"), eventTypesOf(orderId));
    }

    private PixSettlementService settlementWith(PixStatusChecker checker, SimpleMeterRegistry meters) {
        return new PixSettlementService(publisher, checker, meters, Duration.ofMinutes(2));
    }

    private long committedCard(String chargeId) {
        long orderId = ORDER_IDS.incrementAndGet();
        QuarkusTransaction.requiringNew().run(() -> {
            Payment payment = Payment.awaitingCard(
                    orderId,
                    new BigDecimal("50.00"),
                    "BRL",
                    "tok" + orderId,
                    LocalDateTime.now().minusHours(1));
            payment.providerChargeId = chargeId;
            payment.persist();
        });
        return orderId;
    }

    @Test
    void expireOverdue_aCardThatTheBankHasNotConfirmedStaysPendingAndIsNotReadBack() {
        long orderId = committedCard("card_" + ORDER_IDS.incrementAndGet());
        PixSettlementService settlement = settlementWith(
                chargeId -> {
                    throw new AssertionError("the check route is for a Pix only");
                },
                new SimpleMeterRegistry());

        assertEquals(0, settlement.expireOverdue());

        assertEquals(PaymentStatus.PENDING, statusOf(orderId));
    }

    @Test
    void confirmPaid_aCardWhoseChargeWasNeverStored_isFoundByTheOrderInItsMetadata() {
        long orderId = committedCard(null);
        PixSettlementService settlement = settlementWith(chargeId -> "PAID", new SimpleMeterRegistry());

        QuarkusTransaction.requiringNew()
                .run(() -> settlement.confirmPaid(
                        "log_card_" + orderId, "card_unseen_" + orderId, String.valueOf(orderId)));

        assertEquals(PaymentStatus.APPROVED, statusOf(orderId));
        assertEquals(List.of("PaymentApproved"), eventTypesOf(orderId));
    }

    @Test
    void confirmPaid_aChargeNoPaymentKnows_isCountedAsMoneyToRefund() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        PixSettlementService settlement = settlementWith(chargeId -> "PAID", meters);
        long orderId = ORDER_IDS.incrementAndGet();

        QuarkusTransaction.requiringNew()
                .run(() -> settlement.confirmPaid("log_x_" + orderId, "card_x_" + orderId, "999"));
        QuarkusTransaction.requiringNew()
                .run(() -> settlement.confirmPaid("log_y_" + orderId, "card_y_" + orderId, null));

        assertEquals(
                2.0, meters.counter(PixSettlementService.UNKNOWN_CHARGE_METRIC).count());
    }
}
