package com.ecommerce.repository;

import com.ecommerce.entity.Order;
import com.ecommerce.entity.OrderStatus;
import io.quarkus.hibernate.orm.panache.PanacheRepository;
import io.quarkus.panache.common.Parameters;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class OrderRepository implements PanacheRepository<Order> {

    private static final Sort NEWEST_FIRST = Sort.descending("createdAt", "id");

    public Optional<Order> findByIdWithItems(Long id) {
        return find(
                        "SELECT o FROM Order o " + "LEFT JOIN FETCH o.items " + "WHERE o.id = :  id",
                        Parameters.with("id", id))
                .firstResultOptional();
    }

    public List<Order> findNewestFirst(int page, int size) {
        return findAll(NEWEST_FIRST).page(page, size).list();
    }

    public List<Order> findByStatus(OrderStatus status, int page, int size) {
        return find("status", NEWEST_FIRST, status).page(page, size).list();
    }

    public List<Order> findByCustomerEmail(String email, int page, int size) {
        return find("customerEmail", NEWEST_FIRST, email).page(page, size).list();
    }

    public List<Order> findByOwnerSubject(String ownerSubject, int page, int size) {
        return find("ownerSubject", NEWEST_FIRST, ownerSubject).page(page, size).list();
    }

    public Optional<Order> findByIdempotencyKey(String idempotencyKey) {
        return find("idempotencyKey", idempotencyKey).firstResultOptional();
    }

    public List<Order> findByPeriod(LocalDateTime start, LocalDateTime end) {
        return list(
                "createdAt BETWEEN :start AND :end",
                Parameters.with("start", start).and("end", end));
    }

    public long countByStatus(OrderStatus status) {
        return count("status", status);
    }

    public List<Order> findPendingOlderThan(int days) {
        LocalDateTime threshold = LocalDateTime.now().minusDays(days);
        return list(
                "status = :status AND createdAt < :threshold",
                Parameters.with("status", OrderStatus.PENDING).and("threshold", threshold));
    }
}
