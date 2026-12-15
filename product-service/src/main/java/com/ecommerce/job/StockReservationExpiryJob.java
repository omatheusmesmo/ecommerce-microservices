package com.ecommerce.job;

import com.ecommerce.service.StockReservationService;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.LocalDateTime;
import org.jboss.logging.Logger;

/**
 * Periodically gives back stock held by reservations nobody confirmed or released, which
 * is what happens when an order's orchestrator dies mid-SAGA. Without it
 * {@code quantityReserved} only grows and available stock shrinks with no order to show for it.
 *
 * <p>Safe to run on several instances at once: each reservation is claimed with an atomic update,
 * so only one sweep ever returns its stock.
 */
@ApplicationScoped
public class StockReservationExpiryJob {

    private static final Logger LOG = Logger.getLogger(StockReservationExpiryJob.class);

    private final StockReservationService reservationService;

    @Inject
    public StockReservationExpiryJob(StockReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @Scheduled(every = "{product.reservation.sweep-interval}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    public void expireOverdueReservations() {
        int expired = reservationService.expireOverdue(LocalDateTime.now());
        if (expired > 0) {
            LOG.infof("Expired %d overdue stock reservation(s)", expired);
        } else {
            LOG.debug("No overdue stock reservations");
        }
    }
}
