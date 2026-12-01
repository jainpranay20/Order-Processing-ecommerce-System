package com.example.inventory.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Deserializes an OrderCreated event from the "Order.events" Kafka topic.
 *
 * @JsonIgnoreProperties(ignoreUnknown = true) makes the consumer resilient to
 * new fields added by the order-service in the future.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderCreatedEventDto(
    String        eventId,
    String        eventType,
    String        orderId,
    String        correlationId,
    String        customerId,
    BigDecimal    totalAmount,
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
