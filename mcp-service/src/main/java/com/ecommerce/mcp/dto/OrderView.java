package com.ecommerce.mcp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

/**
 * An order as the order-service returns it. The status moves on after creation, as the payment and
 * the stock reservation are settled, so a fresh order is usually still PENDING. While it waits for a
 * Pix, {@code payment} carries the code the customer pays with.
 */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderView(
        Long id,
        String customerName,
        String customerEmail,
        String status,
        MoneyView totalAmount,
        MoneyView shippingCost,
        AddressView shippingAddress,
        List<OrderItemView> items,
        String createdAt,
        String updatedAt,
        PendingPaymentView payment) {}
