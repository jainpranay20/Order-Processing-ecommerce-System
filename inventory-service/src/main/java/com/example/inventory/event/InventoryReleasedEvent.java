package com.example.inventory.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published when a previously reserved inventory is returned to available stock.
 * Triggered by PaymentRejected — the order will not proceed.
 */
public record InventoryReleasedEvent(
    String eventId,
    String eventType,
    String orderId,
    String correlationId,
    Instant occurredAt
) {
    public static InventoryReleasedEvent of(String orderId, String correlationId) {
        return new InventoryReleasedEvent(
            UUID.randomUUID().toString(),
            "InventoryReleased",
            orderId,
            correlationId,
            Instant.now()
        );
    }
}
