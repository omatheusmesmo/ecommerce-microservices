package com.ecommerce.entity;

import com.ecommerce.valueobject.Address;
import com.ecommerce.valueobject.Money;
import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "orders")
@SequenceGenerator(name = "orders_seq_gen", sequenceName = "orders_seq", allocationSize = 50)
public class Order extends PanacheEntity {

    @Column(nullable = false)
    public String customerName;

    @Column(nullable = false)
    public String customerEmail;

    @Column(unique = true)
    public String idempotencyKey;

    @Column(length = 64)
    public String ownerSubject;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    public PaymentMethod paymentMethod = PaymentMethod.PIX;

    @Column(length = 100)
    public String paymentChargeId;

    @Column(columnDefinition = "TEXT")
    public String paymentUrl;

    @Column(columnDefinition = "TEXT")
    public String paymentBrCode;

    @Column(columnDefinition = "TEXT")
    public String paymentQrCodeBase64;

    public LocalDateTime paymentExpiresAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    public OrderStatus status;

    @Embedded
    @AttributeOverride(
            name = "amount",
            column = @Column(name = "total_amount", nullable = false, precision = 10, scale = 2))
    @AttributeOverride(name = "currency", column = @Column(name = "total_currency", nullable = false, length = 3))
    public Money totalAmount;

    @Embedded
    @AttributeOverride(
            name = "amount",
            column = @Column(name = "shipping_cost", nullable = false, precision = 10, scale = 2))
    @AttributeOverride(name = "currency", column = @Column(name = "shipping_currency", nullable = false, length = 3))
    public Money shippingCost;

    // Snapshot of the addresses at the time the order was placed; immutable afterwards
    @Embedded
    @AttributeOverride(name = "street", column = @Column(name = "shipping_street", updatable = false))
    @AttributeOverride(name = "number", column = @Column(name = "shipping_number", length = 20, updatable = false))
    @AttributeOverride(name = "complement", column = @Column(name = "shipping_complement", updatable = false))
    @AttributeOverride(name = "city", column = @Column(name = "shipping_city", length = 100, updatable = false))
    @AttributeOverride(name = "state", column = @Column(name = "shipping_state", length = 100, updatable = false))
    @AttributeOverride(name = "zipCode", column = @Column(name = "shipping_zip_code", length = 20, updatable = false))
    @AttributeOverride(name = "country", column = @Column(name = "shipping_country", length = 100, updatable = false))
    public Address shippingAddress;

    @Embedded
    @AttributeOverride(name = "street", column = @Column(name = "billing_street", updatable = false))
    @AttributeOverride(name = "number", column = @Column(name = "billing_number", length = 20, updatable = false))
    @AttributeOverride(name = "complement", column = @Column(name = "billing_complement", updatable = false))
    @AttributeOverride(name = "city", column = @Column(name = "billing_city", length = 100, updatable = false))
    @AttributeOverride(name = "state", column = @Column(name = "billing_state", length = 100, updatable = false))
    @AttributeOverride(name = "zipCode", column = @Column(name = "billing_zip_code", length = 20, updatable = false))
    @AttributeOverride(name = "country", column = @Column(name = "billing_country", length = 100, updatable = false))
    public Address billingAddress;

    @Column(nullable = false, updatable = false)
    public LocalDateTime createdAt;

    @Column(nullable = false)
    public LocalDateTime updatedAt;

    @Version
    @Column(nullable = false)
    public Long version;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<OrderItem> items = new ArrayList<>();

    public Order() {
        this.status = OrderStatus.PENDING;
        this.totalAmount = Money.zero(Money.DEFAULT_CURRENCY);
        this.shippingCost = Money.zero(Money.DEFAULT_CURRENCY);
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
    }

    public Order(String customerName, String customerEmail) {
        this();
        this.customerName = customerName;
        this.customerEmail = customerEmail;
    }

    public List<OrderItem> getItems() {
        return items;
    }

    public void addItem(OrderItem item) {
        items.add(item);
        item.order = this;
    }

    public void removeItem(OrderItem item) {
        items.remove(item);
        item.order = null;
    }

    public void calculateTotal() {
        Money subtotal = items.stream()
                .map(OrderItem::getSubtotal)
                .reduce(Money::add)
                .orElse(Money.zero(this.shippingCost.currency()));
        this.totalAmount = subtotal.add(this.shippingCost);
    }

    /**
     * Records what the customer has to pay, as announced by the payment-service: the Pix code and
     * QR code, or the link of the page where a card is entered.
     */
    public void awaitPayment(
            String chargeId, String brCode, String qrCodeBase64, String paymentUrl, LocalDateTime expiresAt) {
        this.paymentChargeId = chargeId;
        this.paymentBrCode = brCode;
        this.paymentQrCodeBase64 = qrCodeBase64;
        this.paymentUrl = paymentUrl;
        this.paymentExpiresAt = expiresAt;
    }

    public void transitionTo(OrderStatus newStatus) {
        if (!status.canTransitionTo(newStatus)) {
            throw new IllegalStateException("Cannot transition order from " + status + " to " + newStatus);
        }
        this.status = newStatus;
    }

    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
