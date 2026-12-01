package com.example.order.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The OrderCreated event payload — published to Kafka via the outbox.
 *
 * This is what Inventory, Payment, and Notification services receive.
 * It is self-contained: consumers do not need to call Order Service to get more data.
 */
public record OrderCreatedEvent(
    String eventId,
    String eventType,
    String orderId,
    String correlationId,
    String customerId,
    BigDecimal totalAmount,
    List<OrderItemDto> items,
    Instant occurredAt
) {
    public record OrderItemDto(String productId, int quantity, BigDecimal unitPrice) {}

    public static OrderCreatedEvent of(UUID orderId, String correlationId, String customerId,
                                        BigDecimal totalAmount, List<OrderItemDto> items) {
        return new OrderCreatedEvent(
            UUID.randomUUID().toString(),
            "OrderCreated",
            orderId.toString(),
            correlationId,
            customerId,
            totalAmount,
            items,
            Instant.now()
        );
    }
}
