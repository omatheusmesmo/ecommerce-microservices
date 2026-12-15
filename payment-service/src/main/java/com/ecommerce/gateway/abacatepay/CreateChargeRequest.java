package com.ecommerce.gateway.abacatepay;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.Map;

/**
 * Body of {@code POST /v2/transparents/create}; {@code amount} is in cents and {@code expiresIn} in
 * seconds. A Pix carries its expiry and the order as external id, a card carries the single-use
 * token, the payer and the installments. AbacatePay ignores the external id of a card charge, so
 * the order id travels as metadata.
 */
@RegisterForReflection
public record CreateChargeRequest(String method, Object data) {

    @RegisterForReflection
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PixData(long amount, Long expiresIn, String description, String externalId) {}

    @RegisterForReflection
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CardData(
            long amount, String token, Payer customer, int installmentCount, Map<String, String> metadata) {}

    @RegisterForReflection
    public record Payer(String name, String email, String taxId, String cellphone) {}

    public static CreateChargeRequest pix(
            long amountInCents, long expiresInSeconds, String description, String externalId) {
        return new CreateChargeRequest("PIX", new PixData(amountInCents, expiresInSeconds, description, externalId));
    }

    public static CreateChargeRequest card(
            long amountInCents, String token, Payer payer, int installments, String orderId) {
        return new CreateChargeRequest(
                "CARD", new CardData(amountInCents, token, payer, installments, Map.of("orderId", orderId)));
    }
}
