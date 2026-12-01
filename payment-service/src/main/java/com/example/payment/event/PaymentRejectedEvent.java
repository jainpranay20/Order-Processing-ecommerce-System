package com.example.payment.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Published when a payment is rejected. Triggers inventory release in the saga.
 * Routed to the "Payment.events" topic via the outbox aggregate_type field.
 */
public record PaymentRejectedEvent(
    String     eventId,
    String     eventType,
    String     orderId,
    String     correlationId,
    BigDecimal amount,
    String     reason,
    Instant    occurredAt
) {
    public static PaymentRejectedEvent of(String orderId, String correlationId,
                                           BigDecimal amount, String reason) {
        return new PaymentRejectedEvent(
            UUID.randomUUID().toString(),
            "PaymentRejected",
            orderId,
            correlationId,
            amount,
            reason,
            Instant.now()
        );
    }
}
