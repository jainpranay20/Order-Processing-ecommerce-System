package com.example.order.dto;

import com.example.order.entity.Order;
import com.example.order.entity.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
    UUID id,
    String correlationId,
    String customerId,
    OrderStatus status,
    BigDecimal totalAmount,
    List<OrderItemDto> items,
    Instant createdAt,
    Instant updatedAt
) {
    public record OrderItemDto(UUID id, String productId, int quantity, BigDecimal unitPrice) {}

    public static OrderResponse from(Order order) {
        return new OrderResponse(
            order.getId(),
            order.getCorrelationId(),
            order.getCustomerId(),
            order.getStatus(),
            order.getTotalAmount(),
            order.getItems().stream()
                .map(i -> new OrderItemDto(i.getId(), i.getProductId(), i.getQuantity(), i.getUnitPrice()))
                .toList(),
            order.getCreatedAt(),
            order.getUpdatedAt()
        );
    }
}
