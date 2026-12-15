package com.ecommerce.webhook;

import io.quarkus.test.junit.QuarkusTestProfile;
import java.util.Map;

/**
 * Turns the schedulers off. The dev outbox publisher deletes committed outbox rows every two
 * seconds, which would race with a test that reads them after an HTTP call.
 */
public class NoSchedulerProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("quarkus.scheduler.enabled", "false");
    }
}
