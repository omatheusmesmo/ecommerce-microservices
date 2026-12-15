package com.ecommerce.payment;

import io.quarkus.test.junit.QuarkusTestProfile;
import java.util.Map;

/** Swaps the gateway for {@link FakeCardGateway} and keeps the schedulers from touching the rows. */
public class CardGatewayProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "quarkus.arc.selected-alternatives",
                FakeCardGateway.class.getName(),
                "quarkus.scheduler.enabled",
                "false");
    }
}
