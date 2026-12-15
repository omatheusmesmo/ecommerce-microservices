package com.ecommerce.gateway.abacatepay;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** The part of a create-charge answer this service reads. */
@RegisterForReflection
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChargeResponse(Charge data, String error) {

    @RegisterForReflection
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Charge(String id, String status, String brCode, String brCodeBase64, String expiresAt) {}
}
