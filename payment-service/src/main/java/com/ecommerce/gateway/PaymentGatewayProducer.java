package com.ecommerce.gateway;

import com.ecommerce.gateway.abacatepay.AbacatePayClient;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;

/**
 * Picks the gateway from {@code payment.provider}: {@code local}, the default, is the
 * deterministic rule, and {@code abacatepay} charges a real Pix. The AbacatePay API key is read
 * only when that provider is chosen, so the default needs no credentials.
 */
@ApplicationScoped
public class PaymentGatewayProducer {

    @Produces
    @ApplicationScoped
    PaymentGateway gateway(
            @ConfigProperty(name = "payment.provider") String provider,
            @ConfigProperty(name = "payment.approval-limit") BigDecimal approvalLimit,
            @ConfigProperty(name = "payment.abacatepay.api-key") java.util.Optional<String> apiKey,
            @ConfigProperty(name = "payment.abacatepay.pix-expires-in") Duration pixExpiresIn,
            @RestClient AbacatePayClient client) {
        return switch (provider) {
            case "local" -> new LocalPaymentGateway(approvalLimit);
            case "abacatepay" ->
                new AbacatePayGateway(
                        client,
                        apiKey.filter(key -> !key.isBlank())
                                .orElseThrow(() -> new IllegalStateException(
                                        "payment.abacatepay.api-key is required when payment.provider is abacatepay")),
                        pixExpiresIn,
                        Clock.systemDefaultZone());
            default -> throw new IllegalStateException("Unknown payment.provider: " + provider);
        };
    }
}
