package com.example.order.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderStatusEventDto(
    String eventId,
    String eventType,
    String orderId,
    String correlationId
) {
}
