package com.example.notification.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A human-readable record of a business event observed on Kafka.
 */
@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private String orderId;

    @Column(name = "correlation_id")
    private String correlationId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(nullable = false, columnDefinition = "text")
    private String message;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Notification() {}

    public static Notification of(String orderId, String correlationId, String eventType, String message) {
        Notification n = new Notification();
        n.id            = UUID.randomUUID();
        n.orderId       = orderId;
        n.correlationId = correlationId;
        n.eventType     = eventType;
        n.message       = message;
        n.createdAt     = Instant.now();
        return n;
    }

    public UUID    getId()            { return id; }
    public String  getOrderId()       { return orderId; }
    public String  getCorrelationId() { return correlationId; }
    public String  getEventType()     { return eventType; }
    public String  getMessage()       { return message; }
    public Instant getCreatedAt()     { return createdAt; }
}
