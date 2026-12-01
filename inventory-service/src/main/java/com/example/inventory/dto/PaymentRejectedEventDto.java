package com.example.inventory.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * Deserializes a PaymentRejected event from the "Payment.events" Kafka topic.
 * The inventory service listens to this in order to release previously reserved stock.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentRejectedEventDto(
    String  eventId,
    String  eventType,
    String  orderId,
    String  correlationId,
    String  reason,
    Instant occurredAt
) {
}
