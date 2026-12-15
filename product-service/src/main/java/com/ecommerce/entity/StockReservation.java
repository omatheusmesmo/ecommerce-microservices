package com.ecommerce.entity;

import com.mongodb.client.model.Filters;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.mongodb.client.model.Updates;
import io.quarkus.mongodb.panache.PanacheMongoEntityBase;
import io.quarkus.mongodb.panache.common.MongoEntity;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bson.codecs.pojo.annotations.BsonId;

/**
 * What the product-service has set aside for one order. Keyed by the order id so
 * that a redelivered command finds the existing document instead of reserving
 * twice: with MongoDB running standalone there is no multi-document transaction
 * to lean on, so the document itself is the idempotency record.
 */
@MongoEntity(collection = "stock_reservations")
public class StockReservation extends PanacheMongoEntityBase {

    @BsonId
    public String id;

    public List<ReservedItem> items = new ArrayList<>();

    public ReservationStatus status = ReservationStatus.RESERVED;

    public String rejectionReason;

    public LocalDateTime createdAt = LocalDateTime.now();

    public LocalDateTime updatedAt = LocalDateTime.now();

    /**
     * The moment after which a reservation still in {@link ReservationStatus#RESERVED} is
     * considered orphaned: its orchestrator never confirmed or released it.
     */
    public LocalDateTime expiresAt;

    public StockReservation() {}

    public StockReservation(long orderId, List<ReservedItem> items, LocalDateTime expiresAt) {
        this.id = idOf(orderId);
        this.items = new ArrayList<>(items);
        this.expiresAt = expiresAt;
    }

    public static String idOf(long orderId) {
        return String.valueOf(orderId);
    }

    public static Optional<StockReservation> findByOrderId(long orderId) {
        return Optional.ofNullable(findById(idOf(orderId)));
    }

    /**
     * Atomically takes one overdue reservation and marks it {@link ReservationStatus#EXPIRED}.
     * The status and deadline checks live in the update filter, so two sweeps (or two instances)
     * can never both claim the same document, and a reservation that was confirmed or released
     * in the meantime no longer matches.
     *
     * @param now the instant to compare deadlines against
     * @return the reservation that was claimed, or empty when none is overdue
     */
    public static Optional<StockReservation> claimExpired(LocalDateTime now) {
        return Optional.ofNullable(StockReservation.<StockReservation>mongoCollection()
                .findOneAndUpdate(
                        Filters.and(
                                Filters.eq("status", ReservationStatus.RESERVED.name()), Filters.lt("expiresAt", now)),
                        Updates.combine(
                                Updates.set("status", ReservationStatus.EXPIRED.name()), Updates.set("updatedAt", now)),
                        new FindOneAndUpdateOptions().returnDocument(ReturnDocument.AFTER)));
    }

    public void markRejected(String reason) {
        this.status = ReservationStatus.REJECTED;
        this.rejectionReason = reason;
        this.updatedAt = LocalDateTime.now();
    }

    public void markStatus(ReservationStatus newStatus) {
        this.status = newStatus;
        this.updatedAt = LocalDateTime.now();
    }

    public record ReservedItem(String productId, int quantity) {}
}
