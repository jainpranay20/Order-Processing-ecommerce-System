package com.example.order.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "order_items")
public class OrderItem {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(name = "product_id", nullable = false)
    private String productId;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "unit_price", nullable = false)
    private BigDecimal unitPrice;

    protected OrderItem() {}

    public static OrderItem of(String productId, int quantity, BigDecimal unitPrice) {
        OrderItem i = new OrderItem();
        i.id        = UUID.randomUUID();
        i.productId = productId;
        i.quantity  = quantity;
        i.unitPrice = unitPrice;
        return i;
    }

    public UUID getId()           { return id; }
    public String getProductId()  { return productId; }
    public int getQuantity()      { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public Order getOrder()       { return order; }

    void setOrder(Order order)    { this.order = order; }
}
