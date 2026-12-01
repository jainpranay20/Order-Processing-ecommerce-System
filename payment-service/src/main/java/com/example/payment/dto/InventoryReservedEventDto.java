package com.example.payment.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Deserializes an InventoryReserved event from the "Inventory.events" Kafka topic.
 *
 * The event carries the reserved items (with unit prices), from which the
 * payment amount is derived.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record InventoryReservedEventDto(
    String        eventId,
    String        eventType,
    String        orderId,
    String        correlationId,
    List<ItemDto> items,
    Instant       occurredAt
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ItemDto(
        String     productId,
        int        quantity,
        BigDecimal unitPrice
    ) {}
}
