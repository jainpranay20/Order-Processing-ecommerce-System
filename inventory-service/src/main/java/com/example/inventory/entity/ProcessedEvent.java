package com.example.inventory.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/**
 * Records each successfully processed Kafka event.
 *
 * Before processing any incoming event the service checks this table.
 * If event_id already exists the event is a duplicate and is skipped
 * without any side-effects (idempotency).
 *
 * Written in the SAME @Transactional as all other side-effects so that
 * a crash between processing and acknowledgement cannot cause double-processing.
 */
@Entity
@Table(name = "processed_events")
public class ProcessedEvent {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, unique = true)
    private String eventId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(name = "processed_at", nullable = false, updatable = false)
    private Instant processedAt;

    protected ProcessedEvent() {}

    public static ProcessedEvent of(String eventId, String eventType) {
        ProcessedEvent e  = new ProcessedEvent();
        e.id          = UUID.randomUUID();
        e.eventId     = eventId;
        e.eventType   = eventType;
        e.processedAt = Instant.now();
        return e;
    }

    public UUID    getId()          { return id; }
    public String  getEventId()     { return eventId; }
    public String  getEventType()   { return eventType; }
    public Instant getProcessedAt() { return processedAt; }
}
