package com.ecommerce.mcp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

/**
 * A product as the product-service returns it, reduced to the fields an assistant needs to pick
 * items for an order.
 */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProductView(
        String id,
        String name,
        String description,
        MoneyView price,
        String categoryId,
        Boolean active,
        List<StockLocationView> stockLocations) {}
