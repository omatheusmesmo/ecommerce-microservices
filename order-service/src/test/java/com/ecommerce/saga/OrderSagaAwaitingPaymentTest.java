package com.ecommerce.saga;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ecommerce.dto.OrderResponse;
import com.ecommerce.entity.Order;
import com.ecommerce.entity.OrderItem;
import com.ecommerce.entity.OrderSaga;
import com.ecommerce.entity.OrderSagaStep;
import com.ecommerce.entity.OrderStatus;
import com.ecommerce.entity.OutboxEvent;
import com.ecommerce.entity.PaymentMethod;
import com.ecommerce.outbox.OrderCommandPublisher;
import com.ecommerce.repository.OrderRepository;
import com.ecommerce.valueobject.Money;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

@QuarkusTest
class OrderSagaAwaitingPaymentTest {

    @Inject
    OrderSagaOrchestrator orchestrator;

    @Inject
    OrderRepository orderRepository;

    private Order orderWaitingForPayment() {
        Order order = new Order("Jane Doe", "jane@example.com");
        order.addItem(new OrderItem("product-1", "Product One", 3, new Money(new BigDecimal("50.00"), "BRL")));
        order.calculateTotal();
        orderRepository.persist(order);
        orchestrator.start(order);
        orchestrator.onStockReserved(order.id);
        return order;
    }

    private OrderSaga sagaOf(Long orderId) {
        return OrderSaga.findByOrderId(orderId).orElseThrow();
    }

    private long commandCount(Long orderId, String eventType) {
        return OutboxEvent.count(
                "aggregateType = ?1 and aggregateId = ?2 and eventType = ?3",
                "OrderCommand",
                orderId.toString(),
                eventType);
    }

    private void pix(Long orderId, LocalDateTime expiresAt) {
        orchestrator.onPaymentPending(orderId, "pix_char_1", "00020126", "data:image/png", null, expiresAt);
    }

    @Test
    @TestTransaction
    void pendingPayment_movesTheSagaToAwaitingPaymentKeepsThePixAndWaitsPastItsExpiry() {
        Order order = orderWaitingForPayment();
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(10);

        pix(order.id, expiresAt);

        OrderSaga saga = sagaOf(order.id);
        assertEquals(OrderSagaStep.AWAITING_PAYMENT, saga.currentStep);
        assertTrue(
                saga.deadlineAt.isAfter(expiresAt),
                "the SAGA must outwait the Pix, which the payment-service declines");
        assertEquals("00020126", order.paymentBrCode);
        assertEquals(OrderStatus.PENDING, order.status);
    }

    @Test
    @TestTransaction
    void theOrderResponseShowsThePixWhilePendingAndNotAfterwards() {
        Order order = orderWaitingForPayment();
        pix(order.id, LocalDateTime.now().plusMinutes(10));

        OrderResponse pending = OrderResponse.from(order);
        assertEquals("00020126", pending.payment().brCode());

        order.transitionTo(OrderStatus.CANCELLED);
        assertNull(OrderResponse.from(order).payment());
    }

    @Test
    @TestTransaction
    void approvalAfterPending_confirmsTheStock() {
        Order order = orderWaitingForPayment();
        pix(order.id, LocalDateTime.now().plusMinutes(10));

        orchestrator.onPaymentApproved(order.id);

        assertEquals(OrderSagaStep.CONFIRM_STOCK, sagaOf(order.id).currentStep);
        assertEquals(1, commandCount(order.id, OrderCommandPublisher.CONFIRM_STOCK_RESERVATION));
    }

    @Test
    @TestTransaction
    void declineAfterPending_releasesTheStockAndCancelsThePayment() {
        Order order = orderWaitingForPayment();
        pix(order.id, LocalDateTime.now().plusMinutes(10));

        orchestrator.onPaymentDeclined(order.id, "The Pix expired before it was paid");

        assertEquals(OrderSagaStep.COMPENSATING, sagaOf(order.id).currentStep);
        assertEquals(1, commandCount(order.id, OrderCommandPublisher.RELEASE_STOCK));
        assertEquals(1, commandCount(order.id, OrderCommandPublisher.CANCEL_PAYMENT));
    }

    @Test
    @TestTransaction
    void cancellingWhileWaiting_releasesTheStockAndCancelsThePayment() {
        Order order = orderWaitingForPayment();
        pix(order.id, LocalDateTime.now().plusMinutes(10));
        assertTrue(orchestrator.holdsStock(order.id));

        orchestrator.compensate(order.id, "Cancelled by the customer");

        assertEquals(1, commandCount(order.id, OrderCommandPublisher.CANCEL_PAYMENT));
        assertEquals(1, commandCount(order.id, OrderCommandPublisher.RELEASE_STOCK));
    }

    @Test
    @TestTransaction
    void declineBeforeAnyPix_doesNotAskToCancelAPaymentThatWasNeverOpened() {
        Order order = orderWaitingForPayment();

        orchestrator.onPaymentDeclined(order.id, "Amount exceeds the approval limit");

        assertEquals(0, commandCount(order.id, OrderCommandPublisher.CANCEL_PAYMENT));
    }

    @Test
    @TestTransaction
    void theSameAnnouncementTwice_keepsTheStepAndItsAttempts() {
        Order order = orderWaitingForPayment();
        pix(order.id, LocalDateTime.now().plusMinutes(10));
        sagaOf(order.id).attempts = 2;

        pix(order.id, LocalDateTime.now().plusMinutes(10));

        OrderSaga saga = sagaOf(order.id);
        assertEquals(OrderSagaStep.AWAITING_PAYMENT, saga.currentStep);
        assertEquals(2, saga.attempts);
    }

    @Test
    @TestTransaction
    void aStalePendingAfterTheApproval_isIgnored() {
        Order order = orderWaitingForPayment();
        orchestrator.onPaymentApproved(order.id);

        pix(order.id, LocalDateTime.now().plusMinutes(10));

        assertEquals(OrderSagaStep.CONFIRM_STOCK, sagaOf(order.id).currentStep);
        assertNull(order.paymentBrCode);
    }

    @Test
    @TestTransaction
    void anOverduePaymentWait_asksThePaymentServiceAgainAndThenAbandonsInsteadOfCompensating() {
        Order order = orderWaitingForPayment();
        pix(order.id, LocalDateTime.now().plusMinutes(10));
        OrderSaga saga = sagaOf(order.id);
        long before = commandCount(order.id, OrderCommandPublisher.PROCESS_PAYMENT);

        saga.deadlineAt = LocalDateTime.now().minusMinutes(1);
        orchestrator.recoverTimedOut(order.id);

        assertEquals(before + 1, commandCount(order.id, OrderCommandPublisher.PROCESS_PAYMENT));
        assertEquals(OrderSagaStep.AWAITING_PAYMENT, saga.currentStep);

        saga.attempts = 3;
        saga.deadlineAt = LocalDateTime.now().minusMinutes(1);
        orchestrator.recoverTimedOut(order.id);

        assertEquals(OrderSagaStep.ABANDONED, saga.currentStep);
        assertFalse(saga.currentStep.canTransitionTo(OrderSagaStep.COMPLETED));
        assertNotNull(saga.failureReason);
    }

    @Test
    @TestTransaction
    void aCardOrder_asksThePaymentServiceForACardAndShowsTheLinkOfThePaymentPage() {
        Order order = new Order("Jane Doe", "jane@example.com");
        order.addItem(new OrderItem("product-1", "Product One", 3, new Money(new BigDecimal("50.00"), "BRL")));
        order.calculateTotal();
        order.paymentMethod = PaymentMethod.CARD;
        orderRepository.persist(order);
        orchestrator.start(order);
        orchestrator.onStockReserved(order.id);

        OutboxEvent command = OutboxEvent.<OutboxEvent>find(
                        "aggregateType = ?1 and aggregateId = ?2 and eventType = ?3",
                        "OrderCommand",
                        order.id.toString(),
                        OrderCommandPublisher.PROCESS_PAYMENT)
                .firstResult();
        assertTrue(command.payload.contains("\"method\":\"CARD\""), command.payload);

        orchestrator.onPaymentPending(
                order.id,
                null,
                null,
                null,
                "https://pay.example.com/pay/secret-token",
                LocalDateTime.now().plusMinutes(10));

        OrderResponse response = OrderResponse.from(order);
        assertEquals("CARD", response.payment().method());
        assertEquals(
                "https://pay.example.com/pay/secret-token", response.payment().paymentUrl());
        assertNull(response.payment().brCode());
        assertEquals(OrderSagaStep.AWAITING_PAYMENT, sagaOf(order.id).currentStep);
    }

    @Test
    @TestTransaction
    void anOrderWithoutAPaymentMethod_isPaidWithAPix() {
        Order order = orderWaitingForPayment();

        assertEquals(PaymentMethod.PIX, order.paymentMethod);
    }
}
