package com.ecommerce.gateway;

import com.ecommerce.gateway.abacatepay.AbacatePayClient;
import com.ecommerce.gateway.abacatepay.ChargeResponse;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.rest.client.inject.RestClient;

/** Reads a Pix charge back from AbacatePay with {@code GET /v2/transparents/check}. */
@ApplicationScoped
public class AbacatePayStatusChecker implements PixStatusChecker {

    private final AbacatePayClient client;
    private final Optional<String> apiKey;

    public AbacatePayStatusChecker(
            @RestClient AbacatePayClient client,
            @ConfigProperty(name = "payment.abacatepay.api-key") Optional<String> apiKey) {
        this.client = client;
        this.apiKey = apiKey;
    }

    @Override
    public String statusOf(String chargeId) {
        String key = apiKey.filter(value -> !value.isBlank())
                .orElseThrow(() -> new IllegalStateException("payment.abacatepay.api-key is not configured"));
        ChargeResponse response = client.check("Bearer " + key, chargeId);
        if (response == null || response.data() == null || response.data().status() == null) {
            throw new IllegalStateException("AbacatePay answered without a status for charge " + chargeId);
        }
        return response.data().status();
    }
}
