package com.example.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Payment aggregate — one row per order.
 *
 * Created through the static factories {@link #authorize} and {@link #reject}
 * so the status/rejectionReason invariants are always consistent.
 */
@Entity
@Table(name = "payments")
public class Payment {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false, unique = true)
    private String orderId;

    @Column(name = "correlation_id")
    private String correlationId;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Column(name = "rejection_reason")
    private String rejectionReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Payment() {}

    public static Payment authorize(String orderId, String correlationId, BigDecimal amount) {
        Payment p = new Payment();
        p.id            = UUID.randomUUID();
        p.orderId       = orderId;
        p.correlationId = correlationId;
        p.amount        = amount;
        p.status        = PaymentStatus.AUTHORIZED;
        p.createdAt     = Instant.now();
        return p;
    }

    public static Payment reject(String orderId, String correlationId, BigDecimal amount, String reason) {
        Payment p = new Payment();
        p.id              = UUID.randomUUID();
        p.orderId         = orderId;
        p.correlationId   = correlationId;
        p.amount          = amount;
        p.status          = PaymentStatus.REJECTED;
        p.rejectionReason = reason;
        p.createdAt       = Instant.now();
        return p;
    }

    public UUID          getId()              { return id; }
    public String        getOrderId()         { return orderId; }
    public String        getCorrelationId()   { return correlationId; }
    public BigDecimal    getAmount()          { return amount; }
    public PaymentStatus getStatus()          { return status; }
    public String        getRejectionReason() { return rejectionReason; }
    public Instant       getCreatedAt()       { return createdAt; }
}
