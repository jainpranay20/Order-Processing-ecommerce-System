package com.example.payment.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Published when a payment is authorized.
 * Routed to the "Payment.events" topic via the outbox aggregate_type field.
 */
public record PaymentAuthorizedEvent(
    String     eventId,
    String     eventType,
    String     orderId,
    String     correlationId,
    BigDecimal amount,
    Instant    occurredAt
) {
    public static PaymentAuthorizedEvent of(String orderId, String correlationId, BigDecimal amount) {
        return new PaymentAuthorizedEvent(
            UUID.randomUUID().toString(),
            "PaymentAuthorized",
            orderId,
            correlationId,
            amount,
            Instant.now()
        );
    }
}
