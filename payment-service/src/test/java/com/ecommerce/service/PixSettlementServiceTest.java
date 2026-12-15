package com.ecommerce.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.OutboxEvent;
import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentStatus;
import com.ecommerce.gateway.ChargeResult;
import com.ecommerce.outbox.PaymentEventPublisher;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

@QuarkusTest
class PixSettlementServiceTest {

    private static final AtomicLong ORDER_IDS = new AtomicLong(System.currentTimeMillis() * 100);

    @Inject
    PaymentEventPublisher publisher;

    @Inject
    PixSettlementService settlement;

    private List<String> eventTypesOf(long orderId) {
        return OutboxEvent.<OutboxEvent>list("aggregateId", String.valueOf(orderId)).stream()
                .map(event -> event.eventType)
                .toList();
    }

    private Payment persistPending(long orderId, LocalDateTime expiresAt) {
        Payment payment = Payment.pending(
                orderId, new BigDecimal("50.00"), "BRL", "pix_char_" + orderId, "code", "qr", expiresAt);
        payment.persist();
        payment.flush();
        return payment;
    }

    @Test
    @TestTransaction
    void process_whenTheGatewayAnswersPending_recordsThePixAndAnnouncesItPending() {
        long orderId = ORDER_IDS.incrementAndGet();
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(10);
        PaymentService service = new PaymentService(
                publisher, command -> new ChargeResult.Pending("pix_char_1", "00020126", "data:image/png", expiresAt));

        PaymentOutcome outcome = service.process(new ProcessPaymentCommand(orderId, new BigDecimal("50.00"), "BRL"));

        assertEquals(
                new PaymentOutcome.Pending(orderId, "pix_char_1", "00020126", "data:image/png", expiresAt), outcome);
        Payment payment = Payment.findById(orderId);
        assertEquals(PaymentStatus.PENDING, payment.status);
        assertEquals("pix_char_1", payment.providerChargeId);
        assertEquals(List.of("PaymentPending"), eventTypesOf(orderId));
    }

    @Test
    @TestTransaction
    void process_repeatedWhilePending_announcesTheSamePixWithoutChargingAgain() {
        long orderId = ORDER_IDS.incrementAndGet();
        int[] calls = {0};
        PaymentService service = new PaymentService(publisher, command -> {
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
    @TestTransaction
    void expireOverdue_declinesAPixThatRanOutBeyondTheGraceAndAnnouncesIt() {
        long orderId = ORDER_IDS.incrementAndGet();
        persistPending(orderId, LocalDateTime.now().minusMinutes(5));

        settlement.expireOverdue();

        Payment payment = Payment.findById(orderId);
        assertEquals(PaymentStatus.DECLINED, payment.status);
        assertEquals(PixSettlementService.EXPIRED_REASON, payment.declineReason);
        assertEquals(List.of("PaymentDeclined"), eventTypesOf(orderId));
    }

    @Test
    @TestTransaction
    void expireOverdue_leavesAPixInsideTheGraceAndAnApprovedPaymentAlone() {
        long insideGrace = ORDER_IDS.incrementAndGet();
        persistPending(insideGrace, LocalDateTime.now().minusSeconds(30));
        long approved = ORDER_IDS.incrementAndGet();
        Payment.approved(approved, new BigDecimal("50.00"), "BRL").persist();

        settlement.expireOverdue();

        assertEquals(PaymentStatus.PENDING, ((Payment) Payment.findById(insideGrace)).status);
        assertEquals(PaymentStatus.APPROVED, ((Payment) Payment.findById(approved)).status);
        assertEquals(List.of(), eventTypesOf(insideGrace));
    }
}
