package com.ecommerce.mcp.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.math.BigDecimal;

@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record MoneyView(BigDecimal amount, String currency) {}
