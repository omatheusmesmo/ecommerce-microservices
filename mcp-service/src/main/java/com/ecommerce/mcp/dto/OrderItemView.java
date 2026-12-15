package com.ecommerce.mcp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderItemView(
        Long id, String productId, String productName, Integer quantity, MoneyView unitPrice, MoneyView subtotal) {}
