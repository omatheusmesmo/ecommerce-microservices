package com.ecommerce.mcp.dto;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * One line of an order as the assistant states it: which product and how many. The name and the
 * price are never taken from the caller; they are read from the product-service.
 */
@RegisterForReflection
public record OrderLine(String productId, int quantity) {}
