package com.example.inventory.dto;

import java.util.UUID;

/**
 * Read model returned by GET /api/inventory/{productId}.
 */
public record InventoryResponse(
    UUID   id,
    String productId,
    String productName,
    int    availableQuantity,
    int    reservedQuantity
) {
}
