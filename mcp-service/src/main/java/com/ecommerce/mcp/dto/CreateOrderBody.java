package com.ecommerce.mcp.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

@RegisterForReflection
public record CreateOrderBody(
        String customerName,
        String customerEmail,
        List<OrderItemBody> items,
        MoneyView shippingCost,
        AddressView shippingAddress,
        AddressView billingAddress,
        @JsonInclude(JsonInclude.Include.NON_NULL) String paymentMethod) {}
