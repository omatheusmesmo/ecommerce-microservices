package com.ecommerce.gateway.abacatepay;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.quarkus.runtime.annotations.RegisterForReflection;

/** Body of {@code POST /v2/transparents/create}; {@code amount} is in cents and {@code expiresIn} in seconds. */
@RegisterForReflection
public record CreateChargeRequest(String method, PixData data) {

    @RegisterForReflection
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PixData(long amount, Long expiresIn, String description, String externalId) {}

    public static CreateChargeRequest pix(
            long amountInCents, long expiresInSeconds, String description, String externalId) {
        return new CreateChargeRequest("PIX", new PixData(amountInCents, expiresInSeconds, description, externalId));
    }
}
