package com.ecommerce.mcp.dto;

import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
public record OrderItemBody(String productId, String productName, Integer quantity, MoneyView unitPrice) {}
