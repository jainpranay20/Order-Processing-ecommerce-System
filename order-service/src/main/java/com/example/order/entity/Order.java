package com.example.order.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The Order aggregate root.
 *
 * STATUS TRANSITIONS (enforced in OrderService):
 *   PENDING → CONFIRMED → PAID
 *   PENDING → INVENTORY_FAILED
 *   CONFIRMED → PAYMENT_FAILED → CANCELLED
 */
@Entity
@Table(name = "orders")
public class Order {

    @Id
    private UUID id;

    @Column(name = "correlation_id", nullable = false)
    private String correlationId;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    @Column(name = "total_amount", nullable = false)
    private BigDecimal totalAmount;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItem> items = new ArrayList<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Order() {}

    public static Order create(String correlationId, String customerId, BigDecimal totalAmount) {
        Order o = new Order();
        o.id            = UUID.randomUUID();
        o.correlationId = correlationId;
        o.customerId    = customerId;
        o.status        = OrderStatus.PENDING;
        o.totalAmount   = totalAmount;
        o.createdAt     = Instant.now();
        o.updatedAt     = Instant.now();
        return o;
    }

    public void transitionTo(OrderStatus newStatus) {
        if (!this.status.canTransitionTo(newStatus)) {
            throw new IllegalStateException(
                "Invalid transition from " + this.status + " to " + newStatus + " for order " + id);
        }
        this.status    = newStatus;
        this.updatedAt = Instant.now();
    }

    public UUID getId()                { return id; }
    public String getCorrelationId()   { return correlationId; }
    public String getCustomerId()      { return customerId; }
    public OrderStatus getStatus()     { return status; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public List<OrderItem> getItems()  { return items; }
    public Instant getCreatedAt()      { return createdAt; }
    public Instant getUpdatedAt()      { return updatedAt; }

    public void addItem(OrderItem item) {
        item.setOrder(this);
        this.items.add(item);
    }
}
