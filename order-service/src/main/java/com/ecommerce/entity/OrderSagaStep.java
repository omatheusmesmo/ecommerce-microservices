package com.ecommerce.entity;

import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Coordination state of the order SAGA, kept separate from {@link OrderStatus} so that
 * business status stays limited to what clients and the notification-service understand.
 *
 * <p>{@code FAILED} means the SAGA stopped with nothing to undo, {@code COMPENSATED} means it
 * stopped after undoing work it had already done, and {@code ABANDONED} means it gave up
 * without learning the outcome of its last command, so it cannot claim either.
 *
 * <p>{@code CONFIRM_STOCK} leads to {@code ABANDONED} rather than {@code COMPENSATING} because
 * a confirmation that went unanswered may well have been applied, and releasing stock that was
 * already consumed would be a worse lie than admitting the outcome is unknown.
 *
 * <p>{@code AWAITING_PAYMENT} is a payment that was started and waits for the customer to pay it, a
 * Pix for instance. It can reach the same exits as {@code PROCESS_PAYMENT} for the same reasons.
 *
 * <p>{@code PROCESS_PAYMENT} can reach both. A declined payment is a known outcome and
 * compensates, but a payment that went unanswered may have charged the customer, and there is
 * no refund step to undo that, so giving up on it is {@code ABANDONED} as well.
 */
@RegisterForReflection
public enum OrderSagaStep {
    RESERVE_STOCK,
    PROCESS_PAYMENT,
    AWAITING_PAYMENT,
    CONFIRM_STOCK,
    COMPENSATING,
    COMPLETED,
    COMPENSATED,
    FAILED,
    ABANDONED;

    private static final Map<OrderSagaStep, Set<OrderSagaStep>> TRANSITIONS = Map.of(
            RESERVE_STOCK, EnumSet.of(PROCESS_PAYMENT, COMPENSATING, FAILED),
            PROCESS_PAYMENT, EnumSet.of(AWAITING_PAYMENT, CONFIRM_STOCK, COMPENSATING, ABANDONED),
            AWAITING_PAYMENT, EnumSet.of(CONFIRM_STOCK, COMPENSATING, ABANDONED),
            CONFIRM_STOCK, EnumSet.of(COMPLETED, ABANDONED),
            COMPENSATING, EnumSet.of(COMPENSATED, ABANDONED),
            COMPLETED, EnumSet.noneOf(OrderSagaStep.class),
            COMPENSATED, EnumSet.noneOf(OrderSagaStep.class),
            FAILED, EnumSet.noneOf(OrderSagaStep.class),
            ABANDONED, EnumSet.noneOf(OrderSagaStep.class));

    public boolean canTransitionTo(OrderSagaStep target) {
        return TRANSITIONS.get(this).contains(target);
    }

    public boolean isTerminal() {
        return TRANSITIONS.get(this).isEmpty();
    }
}
