package com.ecommerce.dto;

import com.ecommerce.entity.Order;
import com.ecommerce.entity.OrderStatus;
import com.ecommerce.valueobject.Address;
import com.ecommerce.valueobject.Money;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDateTime;
import java.util.List;

public record OrderResponse(
        Long id,
        String customerName,
        String customerEmail,
        OrderStatus status,
        Money totalAmount,
        Money shippingCost,
        Address shippingAddress,
        Address billingAddress,
        List<OrderItemResponse> items,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) PendingPaymentResponse payment) {
    public static OrderResponse from(Order order) {
        return new OrderResponse(
                order.id,
                order.customerName,
                order.customerEmail,
                order.status,
                order.totalAmount,
                order.shippingCost,
                order.shippingAddress,
                order.billingAddress,
                order.getItems().stream().map(OrderItemResponse::from).toList(),
                order.createdAt,
                order.updatedAt,
                pendingPaymentOf(order));
    }

    private static PendingPaymentResponse pendingPaymentOf(Order order) {
        return order.status == OrderStatus.PENDING ? PendingPaymentResponse.from(order) : null;
    }

    public static OrderResponse fromWithoutItems(Order order) {
        return new OrderResponse(
                order.id,
                order.customerName,
                order.customerEmail,
                order.status,
                order.totalAmount,
                order.shippingCost,
                order.shippingAddress,
                order.billingAddress,
                List.of(),
                order.createdAt,
                order.updatedAt,
                pendingPaymentOf(order));
    }
}
