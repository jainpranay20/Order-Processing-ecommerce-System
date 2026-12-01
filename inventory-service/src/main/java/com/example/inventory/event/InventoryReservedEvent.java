package com.example.inventory.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Published when all items in an order were successfully reserved.
 * Routed to "Inventory.events" topic via the outbox aggregate_type field.
 */
public record InventoryReservedEvent(
    String eventId,
    String eventType,
    String orderId,
    String correlationId,
    List<ItemDto> items,
    Instant occurredAt
) {
    public record ItemDto(String productId, int quantity, BigDecimal unitPrice) {}

    public static InventoryReservedEvent of(String orderId, String correlationId,
                                             List<ItemDto> items) {
        return new InventoryReservedEvent(
            UUID.randomUUID().toString(),
            "InventoryReserved",
            orderId,
            correlationId,
            items,
            Instant.now()
        );
    }
}
