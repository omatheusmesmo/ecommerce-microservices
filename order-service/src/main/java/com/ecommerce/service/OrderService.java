package com.ecommerce.service;

import com.ecommerce.dto.CreateOrderRequest;
import com.ecommerce.dto.OrderResponse;
import com.ecommerce.entity.Order;
import com.ecommerce.entity.OrderItem;
import com.ecommerce.entity.OrderStatus;
import com.ecommerce.entity.PaymentMethod;
import com.ecommerce.outbox.OrderEventPublisher;
import com.ecommerce.repository.OrderRepository;
import com.ecommerce.saga.OrderSagaOrchestrator;
import com.ecommerce.security.Caller;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.eclipse.microprofile.faulttolerance.Timeout;
import org.jboss.logging.Logger;

@ApplicationScoped
public class OrderService {

    private static final Logger LOG = Logger.getLogger(OrderService.class);

    @Inject
    OrderRepository orderRepository;

    @Inject
    OrderEventPublisher eventPublisher;

    @Inject
    OrderSagaOrchestrator sagaOrchestrator;

    public OrderResponse createOrder(CreateOrderRequest request, String idempotencyKey) {
        return createOrder(request, idempotencyKey, null);
    }

    @Transactional
    public OrderResponse createOrder(CreateOrderRequest request, String idempotencyKey, String ownerSubject) {
        LOG.infof("Creating order for customer: %s", request.customerName());

        String key = (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey;
        if (key != null) {
            Optional<Order> existing = orderRepository.findByIdempotencyKey(key);
            if (existing.isPresent()) {
                if (ownerSubject != null && !ownerSubject.equals(existing.get().ownerSubject)) {
                    throw new IllegalArgumentException("The idempotency key is already in use");
                }
                LOG.infof("Order creation deduped by idempotency key: %s", key);
                return OrderResponse.from(existing.get());
            }
        }

        Order order = new Order(request.customerName(), request.customerEmail());
        order.idempotencyKey = key;
        order.ownerSubject = ownerSubject;
        order.paymentMethod = PaymentMethod.from(request.paymentMethod());
        order.shippingCost = request.shippingCost();
        order.shippingAddress = request.shippingAddress();
        order.billingAddress = request.billingAddress() != null ? request.billingAddress() : request.shippingAddress();

        for (var itemReq : request.items()) {
            OrderItem item =
                    new OrderItem(itemReq.productId(), itemReq.productName(), itemReq.quantity(), itemReq.unitPrice());
            order.addItem(item);
        }

        order.calculateTotal();

        orderRepository.persist(order);

        LOG.infof(
                "Order %d created with %d items, total: %s",
                order.id, order.getItems().size(), order.totalAmount);

        OrderResponse response = OrderResponse.from(order);

        eventPublisher.publishOrderCreated(response);
        sagaOrchestrator.start(order);

        return response;
    }

    @Timeout(value = 5, unit = ChronoUnit.SECONDS)
    public OrderResponse findById(Long id) {
        LOG.debugf("Finding order by ID: %d", id);

        return orderRepository
                .findByIdWithItems(id)
                .map(OrderResponse::from)
                .orElseThrow(() -> new NoSuchElementException("Order not found with id: " + id));
    }

    /**
     * Finds an order the caller may see. An order that belongs to someone else is reported as not
     * found, so its existence is not disclosed.
     */
    @Timeout(value = 5, unit = ChronoUnit.SECONDS)
    public OrderResponse findById(Long id, Caller caller) {
        LOG.debugf("Finding order by ID: %d", id);

        return orderRepository
                .findByIdWithItems(id)
                .filter(caller::canAccess)
                .map(OrderResponse::from)
                .orElseThrow(() -> new NoSuchElementException("Order not found with id: " + id));
    }

    @Timeout(value = 5, unit = ChronoUnit.SECONDS)
    public List<OrderResponse> findAll(int page, int size) {
        LOG.debugf("Listing orders, page %d", page);

        return orderRepository.findNewestFirst(page, size).stream()
                .map(OrderResponse::fromWithoutItems)
                .toList();
    }

    /**
     * Lists the orders the given subject placed, newest first, one page at a time.
     */
    @Timeout(value = 5, unit = ChronoUnit.SECONDS)
    public List<OrderResponse> findByOwner(String ownerSubject, int page, int size) {
        LOG.debugf("Listing orders of one owner, page %d", page);

        return orderRepository.findByOwnerSubject(ownerSubject, page, size).stream()
                .map(OrderResponse::fromWithoutItems)
                .toList();
    }

    @Timeout(value = 5, unit = ChronoUnit.SECONDS)
    public List<OrderResponse> findByStatus(OrderStatus status, int page, int size) {
        LOG.debugf("Finding orders by status: %s", status);

        return orderRepository.findByStatus(status, page, size).stream()
                .map(OrderResponse::fromWithoutItems)
                .toList();
    }

    @Timeout(value = 5, unit = ChronoUnit.SECONDS)
    public List<OrderResponse> findByCustomerEmail(String email, int page, int size) {
        LOG.debugf("Finding orders by customer email: %s", email);

        return orderRepository.findByCustomerEmail(email, page, size).stream()
                .map(OrderResponse::fromWithoutItems)
                .toList();
    }

    @Transactional
    public OrderResponse updateStatus(Long id, OrderStatus newStatus) {
        LOG.infof("Updating order %d status to:  %s", id, newStatus);

        Order order = orderRepository
                .findByIdOptional(id)
                .orElseThrow(() -> new NoSuchElementException("Order not found with id: " + id));

        return applyTransition(order, newStatus);
    }

    @Transactional
    public void cancelOrder(Long id, Caller caller) {
        Order order = orderRepository
                .findByIdOptional(id)
                .filter(caller::canAccess)
                .orElseThrow(() -> new NoSuchElementException("Order not found with id: " + id));

        cancelOrder(order);
    }

    @Transactional
    public void cancelOrder(Long id) {
        Order order = orderRepository
                .findByIdOptional(id)
                .orElseThrow(() -> new NoSuchElementException("Order not found with id: " + id));

        cancelOrder(order);
    }

    private void cancelOrder(Order order) {
        Long id = order.id;
        LOG.infof("Cancelling order:  %d", id);

        if (sagaOrchestrator.holdsStock(id)) {
            sagaOrchestrator.compensate(id, "Cancelled by the customer");
            LOG.infof("Order %d cancellation is compensating; status follows the stock release", id);
            return;
        }

        applyTransition(order, OrderStatus.CANCELLED);
    }

    private OrderResponse applyTransition(Order order, OrderStatus newStatus) {
        OrderStatus oldStatus = order.status;

        order.transitionTo(newStatus);
        orderRepository.persist(order);

        eventPublisher.publishStatusChanged(order, oldStatus);

        LOG.infof("Order %d status updated from %s to %s", order.id, oldStatus, newStatus);

        return OrderResponse.fromWithoutItems(order);
    }
}
