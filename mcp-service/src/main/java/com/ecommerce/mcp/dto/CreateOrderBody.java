package com.ecommerce.mcp.dto;

import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

@RegisterForReflection
public record CreateOrderBody(
        String customerName,
        String customerEmail,
        List<OrderItemBody> items,
        MoneyView shippingCost,
        AddressView shippingAddress,
        AddressView billingAddress) {}
