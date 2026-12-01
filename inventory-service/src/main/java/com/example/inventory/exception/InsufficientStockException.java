package com.example.inventory.exception;

/**
 * Thrown when a product does not have enough available stock to satisfy a reservation request.
 *
 * This is a business exception — it is caught by InventoryService and results in an
 * InventoryRejected outbox event rather than an HTTP error (the flow is asynchronous).
 */
public class InsufficientStockException extends RuntimeException {

    public InsufficientStockException(String message) {
        super(message);
    }
}
