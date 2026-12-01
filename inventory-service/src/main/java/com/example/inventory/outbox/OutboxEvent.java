package com.example.inventory.outbox;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/**
 * Outbox event entity.
 *
 * This row is written in the SAME @Transactional as the business entity.
 * Debezium reads it from the PostgreSQL WAL and publishes to Kafka.
 * The application code NEVER calls Kafka directly.
 *
 * FIELD-TO-KAFKA MAPPING (via Outbox Event Router SMT):
 *   aggregate_type → Kafka topic suffix: "Inventory" → "Inventory.events"
 *   aggregate_id   → Kafka message KEY  (ensures partition ordering per order)
 *   payload        → Kafka message VALUE (the full event JSON)
 *   id             → passed as Kafka header "id" (used for consumer idempotency)
 */
@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    @Id
    private UUID id;

    @Column(name = "aggregate_type", nullable = false)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false)
    private String aggregateId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(nullable = false, columnDefinition = "jsonb")
    @org.hibernate.annotations.ColumnTransformer(write = "?::jsonb")
    private String payload;

    @Column(name = "correlation_id")
    private String correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected OutboxEvent() {}

    public static OutboxEvent of(String aggregateType, String aggregateId,
                                  String eventType, String payload, String correlationId) {
        OutboxEvent e   = new OutboxEvent();
        e.id            = UUID.randomUUID();
        e.aggregateType = aggregateType;
        e.aggregateId   = aggregateId;
        e.eventType     = eventType;
        e.payload       = payload;
        e.correlationId = correlationId;
        e.createdAt     = Instant.now();
        return e;
    }

    public UUID    getId()              { return id; }
    public String  getAggregateType()   { return aggregateType; }
    public String  getAggregateId()     { return aggregateId; }
    public String  getEventType()       { return eventType; }
    public String  getPayload()         { return payload; }
    public String  getCorrelationId()   { return correlationId; }
    public Instant getCreatedAt()       { return createdAt; }
}
