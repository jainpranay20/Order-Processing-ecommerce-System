package com.example.order.entity;

import java.util.Set;

public enum OrderStatus {
    PENDING,
    CONFIRMED,
    INVENTORY_FAILED,
    PAID,
    PAYMENT_FAILED,
    CANCELLED;

    private static final java.util.Map<OrderStatus, Set<OrderStatus>> VALID_TRANSITIONS =
        java.util.Map.of(
            PENDING,             Set.of(CONFIRMED, INVENTORY_FAILED),
            CONFIRMED,           Set.of(PAID, PAYMENT_FAILED),
            PAYMENT_FAILED,      Set.of(CANCELLED),
            INVENTORY_FAILED,    Set.of(),
            PAID,                Set.of(),
            CANCELLED,           Set.of()
        );

    public boolean canTransitionTo(OrderStatus next) {
        return VALID_TRANSITIONS.getOrDefault(this, Set.of()).contains(next);
    }
}
