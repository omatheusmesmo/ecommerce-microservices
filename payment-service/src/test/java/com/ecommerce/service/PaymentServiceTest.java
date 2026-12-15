package com.ecommerce.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.ecommerce.command.ProcessPaymentCommand;
import com.ecommerce.entity.OutboxEvent;
import com.ecommerce.entity.Payment;
import com.ecommerce.entity.PaymentStatus;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

@QuarkusTest
class PaymentServiceTest {

    private static final AtomicLong ORDER_IDS = new AtomicLong(System.currentTimeMillis());

    @Inject
    PaymentService paymentService;

    @Test
    @TestTransaction
    void process_belowTheLimit_approvesRecordsAndAnnouncesThroughTheOutbox() {
        long orderId = ORDER_IDS.incrementAndGet();

        PaymentOutcome outcome = paymentService.process(command(orderId, "250.00"));

        assertEquals(new PaymentOutcome.Approved(orderId, new BigDecimal("250.00"), "BRL"), outcome);
        Payment payment = Payment.findById(orderId);
        assertNotNull(payment);
        assertEquals(PaymentStatus.APPROVED, payment.status);

        OutboxEvent event = onlyOutboxEventFor(orderId);
        assertEquals("Payment", event.aggregateType);
        assertEquals("PaymentApproved", event.eventType);
    }

    @Test
    @TestTransaction
    void process_aboveTheLimit_declinesWithTheReason() {
        long orderId = ORDER_IDS.incrementAndGet();

        PaymentOutcome outcome = paymentService.process(command(orderId, "10000.01"));

        assertEquals(new PaymentOutcome.Declined(orderId, "Amount exceeds the approval limit"), outcome);
        assertEquals(PaymentStatus.DECLINED, ((Payment) Payment.findById(orderId)).status);
        assertEquals("PaymentDeclined", onlyOutboxEventFor(orderId).eventType);
    }

    @Test
    @TestTransaction
    void process_atTheLimit_isStillApproved() {
        long orderId = ORDER_IDS.incrementAndGet();

        PaymentOutcome outcome = paymentService.process(command(orderId, "10000.00"));

        assertInstanceOf(PaymentOutcome.Approved.class, outcome);
    }

    @Test
    @TestTransaction
    void process_nonPositiveOrMissingAmountOrCurrency_isDeclinedInsteadOfFailing() {
        assertInstanceOf(
                PaymentOutcome.Declined.class, paymentService.process(command(ORDER_IDS.incrementAndGet(), "0.00")));
        assertInstanceOf(
                PaymentOutcome.Declined.class, paymentService.process(command(ORDER_IDS.incrementAndGet(), "-5.00")));
        assertInstanceOf(
                PaymentOutcome.Declined.class,
                paymentService.process(new ProcessPaymentCommand(ORDER_IDS.incrementAndGet(), null, "BRL")));
        assertInstanceOf(
                PaymentOutcome.Declined.class,
                paymentService.process(new ProcessPaymentCommand(ORDER_IDS.incrementAndGet(), BigDecimal.TEN, null)));
    }

    @Test
    @TestTransaction
    void process_repeatedForTheSameOrder_keepsTheFirstDecisionAndAnnouncesItAgain() {
        long orderId = ORDER_IDS.incrementAndGet();
        paymentService.process(command(orderId, "10000.01"));

        PaymentOutcome replay = paymentService.process(command(orderId, "5.00"));

        assertInstanceOf(PaymentOutcome.Declined.class, replay);
        assertEquals(1, Payment.count("orderId", orderId));
        List<OutboxEvent> announced = OutboxEvent.list("aggregateId", String.valueOf(orderId));
        assertEquals(2, announced.size());
        assertEquals("PaymentDeclined", announced.get(0).eventType);
        assertEquals("PaymentDeclined", announced.get(1).eventType);
    }

    private ProcessPaymentCommand command(long orderId, String amount) {
        return new ProcessPaymentCommand(orderId, new BigDecimal(amount), "BRL");
    }

    @Test
    @TestTransaction
    void cancel_aPendingPix_declinesItWithoutAnnouncingAnything() {
        long orderId = ORDER_IDS.incrementAndGet();
        Payment.pending(
                        orderId,
                        new BigDecimal("50.00"),
                        "BRL",
                        "pix_char_" + orderId,
                        "code",
                        "qr",
                        LocalDateTime.now().plusMinutes(10))
                .persist();

        paymentService.cancel(orderId);

        Payment payment = Payment.findById(orderId);
        assertEquals(PaymentStatus.DECLINED, payment.status);
        assertEquals("The order was cancelled", payment.declineReason);
        assertEquals(0, OutboxEvent.count("aggregateId", String.valueOf(orderId)));
    }

    @Test
    @TestTransaction
    void cancel_anApprovedOrUnknownPayment_changesNothing() {
        long approved = ORDER_IDS.incrementAndGet();
        paymentService.process(command(approved, "50.00"));

        paymentService.cancel(approved);
        paymentService.cancel(ORDER_IDS.incrementAndGet());

        assertEquals(PaymentStatus.APPROVED, ((Payment) Payment.findById(approved)).status);
    }

    private OutboxEvent onlyOutboxEventFor(long orderId) {
        List<OutboxEvent> events = OutboxEvent.list("aggregateId", String.valueOf(orderId));
        assertEquals(1, events.size());
        return events.get(0);
    }
}
