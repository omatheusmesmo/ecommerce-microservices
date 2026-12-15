package com.ecommerce.job;

import com.ecommerce.service.PixSettlementService;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/** Declines the Pix payments nobody paid in time; AbacatePay does not announce an expired Pix. */
@ApplicationScoped
public class PixExpiryJob {

    @Inject
    PixSettlementService settlement;

    @Scheduled(every = "30s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void expireOverdue() {
        settlement.expireOverdue();
    }
}
