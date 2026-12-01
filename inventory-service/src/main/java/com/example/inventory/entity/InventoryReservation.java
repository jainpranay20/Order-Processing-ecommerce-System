package com.example.inventory.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/**
 * Tracks the reservation state for a single order.
 *
 * One row exists per order. UNIQUE constraint on order_id prevents duplicate
 * reservations at the DB level (belt-and-suspenders with the processed_events check).
 */
@Entity
@Table(name = "inventory_reservations")
public class InventoryReservation {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false, unique = true)
    private String orderId;

    @Column(name = "correlation_id")
    private String correlationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ReservationStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected InventoryReservation() {}

    // -------------------------------------------------------------------------
    // Factory
    // -------------------------------------------------------------------------

    /**
     * Create a new reservation in RESERVED state.
     */
    public static InventoryReservation create(String orderId, String correlationId) {
        InventoryReservation r = new InventoryReservation();
        r.id             = UUID.randomUUID();
        r.orderId        = orderId;
        r.correlationId  = correlationId;
        r.status         = ReservationStatus.RESERVED;
        r.createdAt      = Instant.now();
        r.updatedAt      = Instant.now();
        return r;
    }

    // -------------------------------------------------------------------------
    // Business methods
    // -------------------------------------------------------------------------

    /**
     * Transition the reservation to RELEASED.
     * Called when the reserved stock is returned to available.
     */
    public void release() {
        this.status    = ReservationStatus.RELEASED;
        this.updatedAt = Instant.now();
    }

    // -------------------------------------------------------------------------
    // Accessors
    // -------------------------------------------------------------------------

    public UUID              getId()            { return id; }
    public String            getOrderId()       { return orderId; }
    public String            getCorrelationId() { return correlationId; }
    public ReservationStatus getStatus()        { return status; }
    public Instant           getCreatedAt()     { return createdAt; }
    public Instant           getUpdatedAt()     { return updatedAt; }
}
