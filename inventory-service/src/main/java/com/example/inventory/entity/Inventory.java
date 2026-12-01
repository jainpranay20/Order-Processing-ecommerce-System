package com.example.inventory.entity;

import com.example.inventory.exception.InsufficientStockException;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/**
 * Represents the stock state for a single product.
 *
 * availableQuantity: units that can be reserved right now.
 * reservedQuantity : units held against open orders (not yet released or confirmed).
 *
 * Invariant: availableQuantity >= 0, reservedQuantity >= 0  (enforced by DB CHECK and here).
 */
@Entity
@Table(name = "inventory")
public class Inventory {

    @Id
    private UUID id;

    @Column(name = "product_id", nullable = false, unique = true)
    private String productId;

    @Column(name = "product_name", nullable = false)
    private String productName;

    @Column(name = "available_quantity", nullable = false)
    private int availableQuantity;

    @Column(name = "reserved_quantity", nullable = false)
    private int reservedQuantity;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Inventory() {}

    // -------------------------------------------------------------------------
    // Business methods
    // -------------------------------------------------------------------------

    /**
     * Reserve {@code qty} units for an order.
     * Decrements availableQuantity and increments reservedQuantity atomically.
     *
     * @throws InsufficientStockException if availableQuantity < qty
     */
    public void reserve(int qty) {
        if (availableQuantity < qty) {
            throw new InsufficientStockException(
                String.format("Insufficient stock for product '%s': requested=%d, available=%d",
                    productId, qty, availableQuantity));
        }
        availableQuantity -= qty;
        reservedQuantity  += qty;
        updatedAt = Instant.now();
    }

    /**
     * Release {@code qty} previously reserved units back to available.
     * Called when a reservation is cancelled (e.g. payment rejected).
     */
    public void release(int qty) {
        availableQuantity += qty;
        reservedQuantity  = Math.max(0, reservedQuantity - qty);
        updatedAt = Instant.now();
    }

    // -------------------------------------------------------------------------
    // Accessors
    // -------------------------------------------------------------------------

    public UUID    getId()                { return id; }
    public String  getProductId()         { return productId; }
    public String  getProductName()       { return productName; }
    public int     getAvailableQuantity() { return availableQuantity; }
    public int     getReservedQuantity()  { return reservedQuantity; }
    public Instant getUpdatedAt()         { return updatedAt; }
}
