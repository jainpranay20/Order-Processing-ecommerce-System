package com.example.inventory.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Published when one or more items in an order cannot be reserved due to insufficient stock.
 * Downstream services (e.g. Order Service) use this to fail the order.
 */
public record InventoryRejectedEvent(
    String eventId,
    String eventType,
    String orderId,
    String correlationId,
    String reason,
    Instant occurredAt
) {
    public static InventoryRejectedEvent of(String orderId, String correlationId, String reason) {
        return new InventoryRejectedEvent(
            UUID.randomUUID().toString(),
            "InventoryRejected",
            orderId,
            correlationId,
            reason,
            Instant.now()
        );
    }
}
