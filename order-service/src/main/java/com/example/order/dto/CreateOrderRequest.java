package com.example.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;

public record CreateOrderRequest(
    @NotBlank(message = "customerId must not be blank")
    String customerId,

    @NotBlank(message = "correlationId must not be blank")
    String correlationId,

    @NotEmpty(message = "items must not be empty")
    @Valid
    List<OrderItemDto> items
) {
    public record OrderItemDto(
        @NotBlank(message = "productId must not be blank")
        String productId,

        @Min(value = 1, message = "quantity must be at least 1")
        int quantity,

        @Positive(message = "unitPrice must be positive")
        BigDecimal unitPrice
    ) {}
}
