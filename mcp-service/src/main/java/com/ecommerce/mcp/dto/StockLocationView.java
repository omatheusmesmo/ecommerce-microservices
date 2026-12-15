package com.ecommerce.mcp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record StockLocationView(String locationId, Integer quantityOnHand, Integer quantityReserved) {}
