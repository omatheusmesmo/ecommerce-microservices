package com.ecommerce.service;

import com.ecommerce.entity.ReservationStatus;
import com.ecommerce.entity.StockReservation;
import com.ecommerce.entity.StockReservation.ReservedItem;
import com.ecommerce.event.ReserveStockCommand;
import com.ecommerce.repository.ProductRepository;
import com.mongodb.ErrorCategory;
import com.mongodb.MongoWriteException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

/**
 * Applies the stock half of the order SAGA. Every operation is keyed by order id and
 * safe to repeat, because the reservation document records the outcome: a redelivered
 * command finds the stored status and replays it instead of touching stock again.
 *
 * <p>MongoDB runs standalone here, so there is no transaction spanning the reservation
 * document and the product documents. Reserving several products is therefore a sequence
 * of atomic single-document updates, and a shortfall on any of them rolls back the ones
 * already taken before reporting the rejection.
 *
 * <p>A reservation whose orchestrator disappears would otherwise hold stock forever, so each one
 * carries an {@code expiresAt} and {@link #expireOverdue} gives back whatever is still unclaimed
 * after it. The time-to-live must outlast the longest a live SAGA can hold stock before it
 * confirms or releases: the order-service's {@code order.saga.reply-timeout} times
 * {@code order.saga.max-attempts}, summed over the steps that run while the reservation is held.
 * Within that bound, expiry can only ever reach a SAGA that has already given up.
 */
@ApplicationScoped
public class StockReservationService {

    private static final Logger LOG = Logger.getLogger(StockReservationService.class);

    private static final int MAX_EXPIRED_PER_SWEEP = 500;

    private final ProductRepository productRepository;
    private final Duration reservationTtl;

    @Inject
    public StockReservationService(
            ProductRepository productRepository,
            @ConfigProperty(name = "product.reservation.ttl") Duration reservationTtl) {
        this.productRepository = productRepository;
        this.reservationTtl = reservationTtl;
    }

    public ReservationOutcome reserve(ReserveStockCommand command) {
        long orderId = command.orderId();
        List<ReservedItem> requested = command.items().stream()
                .map(item -> new ReservedItem(item.productId(), item.quantity()))
                .toList();

        StockReservation reservation =
                new StockReservation(orderId, requested, LocalDateTime.now().plus(reservationTtl));
        try {
            reservation.persist();
        } catch (MongoWriteException e) {
            if (e.getError().getCategory() != ErrorCategory.DUPLICATE_KEY) {
                throw e;
            }
            StockReservation decided = require(orderId);
            LOG.infof("Stock reservation for order %d already decided as %s, replaying it", orderId, decided.status);
            return outcomeOf(orderId, decided);
        }

        List<ReservedItem> taken = new ArrayList<>();
        for (ReservedItem item : requested) {
            if (productRepository.reserveStock(item.productId(), item.quantity()) == 0) {
                giveBack(taken);
                String reason = "Insufficient stock for product " + item.productId();
                reservation.markRejected(reason);
                reservation.update();
                LOG.infof("Stock reservation rejected for order %d: %s", orderId, reason);
                return new ReservationOutcome.Rejected(orderId, reason);
            }
            taken.add(item);
        }

        LOG.infof("Stock reserved for order %d across %d product(s)", orderId, taken.size());
        return new ReservationOutcome.Reserved(orderId);
    }

    private ReservationOutcome outcomeOf(long orderId, StockReservation reservation) {
        return switch (reservation.status) {
            case REJECTED -> new ReservationOutcome.Rejected(orderId, reservation.rejectionReason);
            case EXPIRED -> new ReservationOutcome.Rejected(orderId, "Stock reservation expired");
            case RESERVED, CONFIRMED, RELEASED -> new ReservationOutcome.Reserved(orderId);
        };
    }

    public StockReservation confirm(long orderId) {
        StockReservation reservation = require(orderId);

        return switch (reservation.status) {
            case CONFIRMED -> reservation;
            case RESERVED -> applyConfirmation(orderId, reservation);
            case REJECTED, RELEASED, EXPIRED ->
                throw new IllegalStateException(
                        "Cannot confirm a " + reservation.status + " reservation for order " + orderId);
        };
    }

    private StockReservation applyConfirmation(long orderId, StockReservation reservation) {
        for (ReservedItem item : reservation.items) {
            if (productRepository.confirmReservation(item.productId(), item.quantity()) == 0) {
                throw new IllegalStateException(
                        "Product " + item.productId() + " no longer holds the reservation for order " + orderId);
            }
        }

        reservation.markStatus(ReservationStatus.CONFIRMED);
        reservation.update();
        LOG.infof("Stock reservation confirmed for order %d", orderId);
        return reservation;
    }

    /**
     * Gives back the stock held for an order, if any is held. A missing reservation is a
     * successful no-op rather than an error: the orchestrator compensates steps it never got an
     * answer for, so a command that never arrived here is exactly the case it is asking about.
     * Failing instead would leave it waiting for a reply that could never come.
     *
     * @return the reservation that was released, or empty when the order never held stock
     */
    public Optional<StockReservation> release(long orderId) {
        Optional<StockReservation> found = StockReservation.findByOrderId(orderId);
        if (found.isEmpty()) {
            LOG.infof("No stock reservation for order %d; nothing to release", orderId);
            return Optional.empty();
        }

        StockReservation reservation = found.get();
        return Optional.of(
                switch (reservation.status) {
                    case RELEASED, REJECTED, EXPIRED -> reservation;
                    case RESERVED -> applyRelease(orderId, reservation);
                    case CONFIRMED ->
                        throw new IllegalStateException("Cannot release a CONFIRMED reservation for order " + orderId);
                });
    }

    private StockReservation applyRelease(long orderId, StockReservation reservation) {
        giveBack(reservation.items);

        reservation.markStatus(ReservationStatus.RELEASED);
        reservation.update();
        LOG.infof("Stock reservation released for order %d", orderId);
        return reservation;
    }

    /**
     * Gives back every reservation whose deadline has passed without being confirmed or released.
     * Each one is claimed with an atomic status change before its stock is returned, so a crash in
     * between leaves stock held (undersold, visible in the log) rather than returned twice, which
     * could hand out units another order has since reserved.
     *
     * @param now the instant to compare deadlines against
     * @return how many reservations were expired in this sweep
     */
    public int expireOverdue(LocalDateTime now) {
        int expired = 0;
        while (expired < MAX_EXPIRED_PER_SWEEP) {
            Optional<StockReservation> claimed = StockReservation.claimExpired(now);
            if (claimed.isEmpty()) {
                break;
            }
            StockReservation reservation = claimed.get();
            giveBack(reservation.items);
            LOG.warnf(
                    "Stock reservation for order %s expired after %s without a decision; stock given back",
                    reservation.id, reservationTtl);
            expired++;
        }
        return expired;
    }

    private StockReservation require(long orderId) {
        return StockReservation.findByOrderId(orderId)
                .orElseThrow(() -> new NoSuchElementException("No stock reservation for order " + orderId));
    }

    private void giveBack(List<ReservedItem> items) {
        for (ReservedItem item : items) {
            if (productRepository.releaseReservation(item.productId(), item.quantity()) == 0) {
                LOG.warnf(
                        "Nothing to give back on product %s for %d unit(s); reservation already gone",
                        item.productId(), item.quantity());
            }
        }
    }
}
