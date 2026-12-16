package com.ecommerce.gateway;

import io.quarkus.test.junit.QuarkusTestProfile;
import java.util.Map;

/**
 * Runs the real AbacatePay gateway instead of the local one. The read timeout is short so a stubbed
 * slow answer ends a test in about a second, and the schedulers are off so the dev outbox publisher
 * does not delete the rows a test reads.
 */
public class AbacatePayWireMockProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "payment.provider",
                "abacatepay",
                "payment.abacatepay.api-key",
                "abc_dev_e2e",
                "quarkus.rest-client.abacatepay.read-timeout",
                "1000",
                "quarkus.scheduler.enabled",
                "false");
    }
}
