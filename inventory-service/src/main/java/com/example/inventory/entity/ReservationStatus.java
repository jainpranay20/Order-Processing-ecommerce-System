package com.example.inventory.entity;

/**
 * Lifecycle states of an inventory reservation.
 *
 * RESERVED — stock has been decremented; waiting for payment confirmation.
 * RELEASED — stock has been returned to available (payment rejected / order cancelled).
 */
public enum ReservationStatus {
    RESERVED,
    RELEASED
}
