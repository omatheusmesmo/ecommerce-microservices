package com.ecommerce.mcp.dto;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The body the order-service takes to move an order to another status.
 */
@RegisterForReflection
public record UpdateStatusBody(String status) {}
