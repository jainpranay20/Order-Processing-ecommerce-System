package com.example.notification.messaging;

import com.example.notification.service.NotificationService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Kafka consumer for the Notification Service.
 *
 * Listens to Order.events, Inventory.events and Payment.events, turns each
 * known event into a human-readable message and records it.
 * Unknown event types are acknowledged and ignored.
 */
@Component
public class NotificationEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(NotificationEventConsumer.class);

    private final NotificationService notificationService;
    private final ObjectMapper        objectMapper;

    public NotificationEventConsumer(NotificationService notificationService, ObjectMapper objectMapper) {
        this.notificationService = notificationService;
        this.objectMapper        = objectMapper;
    }

    @KafkaListener(
        topics  = {"Order.events", "Inventory.events", "Payment.events"},
        groupId = "notification-service"
    )
    public void onEvent(String message, Acknowledgment ack) {
        try {
            Map<String, Object> event = objectMapper.readValue(message, new TypeReference<>() {});

            String eventId       = asString(event.get("eventId"));
            String eventType     = asString(event.get("eventType"));
            String orderId       = asString(event.get("orderId"));
            String correlationId = asString(event.get("correlationId"));

            MDC.put("orderId", orderId);
            MDC.put("correlationId", correlationId);

            String text = buildMessage(eventType, orderId, event);
            if (text == null) {
                log.debug("Ignoring event with eventType={}", eventType);
                ack.acknowledge();
                return;
            }

            log.info("Received {} event. orderId={}, eventId={}", eventType, orderId, eventId);

            notificationService.recordNotification(eventId, eventType, orderId, correlationId, text);

            ack.acknowledge();
        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize event — sending to DLT. error={}", e.getMessage());
            throw new IllegalArgumentException("Deserialization failure", e);
        } catch (Exception e) {
            log.error("Error recording notification — will retry. error={}", e.getMessage(), e);
            throw e;
        } finally {
            MDC.clear();
        }
    }

    /** Returns a human-readable message, or null for unhandled event types. */
    private String buildMessage(String eventType, String orderId, Map<String, Object> event) {
        if (eventType == null) {
            return null;
        }
        return switch (eventType) {
            case "OrderCreated"      -> "Order " + orderId + " has been created.";
            case "InventoryReserved" -> "Inventory has been reserved for order " + orderId + ".";
            case "InventoryRejected" -> "Inventory reservation was rejected for order " + orderId
                                        + reasonSuffix(event);
            case "InventoryReleased" -> "Reserved inventory has been released for order " + orderId + ".";
            case "PaymentAuthorized" -> "Payment has been authorized for order " + orderId + ".";
            case "PaymentRejected"   -> "Payment was rejected for order " + orderId + reasonSuffix(event);
            default                  -> null;
        };
    }

    private String reasonSuffix(Map<String, Object> event) {
        String reason = asString(event.get("reason"));
        return reason == null ? "." : ". Reason: " + reason;
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }
}
