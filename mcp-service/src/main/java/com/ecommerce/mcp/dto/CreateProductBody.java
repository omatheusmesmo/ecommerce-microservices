package com.ecommerce.mcp.dto;

import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

/**
 * The body the product-service takes to create a product.
 */
@RegisterForReflection
public record CreateProductBody(
        String name, String description, MoneyView price, List<StockLocationView> stockLocations, String categoryId) {}
