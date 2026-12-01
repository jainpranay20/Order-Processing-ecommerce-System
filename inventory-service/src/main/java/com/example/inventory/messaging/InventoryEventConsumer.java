package com.example.inventory.messaging;

import com.example.inventory.dto.OrderCreatedEventDto;
import com.example.inventory.dto.PaymentRejectedEventDto;
import com.example.inventory.service.InventoryService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Kafka event consumer for the Inventory Service.
 *
 * Listens on two topics:
 *   Order.events   — handles OrderCreated to reserve stock
 *   Payment.events — handles PaymentRejected to release stock
 *
 * Acknowledgement strategy (MANUAL_IMMEDIATE):
 *   - ack.acknowledge() is called only on successful processing.
 *   - On exception the message is NOT acknowledged; the DefaultErrorHandler
 *     in KafkaConfig retries up to 3 times then publishes to the DLT.
 *
 * Idempotency:
 *   Unknown or already-processed event types are acknowledged immediately
 *   (no-op) so they don't block the partition.
 */
@Component
public class InventoryEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(InventoryEventConsumer.class);

    private final InventoryService inventoryService;
    private final ObjectMapper     objectMapper;

    public InventoryEventConsumer(InventoryService inventoryService, ObjectMapper objectMapper) {
        this.inventoryService = inventoryService;
        this.objectMapper     = objectMapper;
    }

    // =========================================================================
    // Order.events listener
    // =========================================================================

    /**
     * Consumes events from the Order.events topic.
     * Only OrderCreated events are processed; all others are acknowledged and skipped.
     */
    @KafkaListener(
        topics       = "Order.events",
        groupId      = "inventory-service",
        containerFactory = "kafkaListenerContainerFactory"
    )
    public void onOrderEvent(String message, Acknowledgment ack) {
        try {
            // Peek at the eventType without full deserialization
            String eventType = extractEventType(message);

            if (!"OrderCreated".equals(eventType)) {
                log.debug("Ignoring Order.events message with eventType={}", eventType);
                ack.acknowledge();
                return;
            }

            OrderCreatedEventDto dto = objectMapper.readValue(message, OrderCreatedEventDto.class);
            MDC.put("orderId",        dto.orderId());
            MDC.put("correlationId",  dto.correlationId());

            log.info("Received OrderCreated event. orderId={}, eventId={}", dto.orderId(), dto.eventId());

            inventoryService.processOrderCreated(dto);

            ack.acknowledge();
            log.info("OrderCreated processed and acknowledged. orderId={}", dto.orderId());

        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize Order.events message — sending to DLT. error={}", e.getMessage());
            // Re-throw as RuntimeException so DefaultErrorHandler can handle it
            throw new IllegalArgumentException("Deserialization failure", e);
        } catch (Exception e) {
            log.error("Error processing OrderCreated event — will retry. error={}", e.getMessage(), e);
            // Do NOT acknowledge — DefaultErrorHandler will retry then DLT
            throw e;
        } finally {
            MDC.clear();
        }
    }

    // =========================================================================
    // Payment.events listener
    // =========================================================================

    /**
     * Consumes events from the Payment.events topic.
     * Only PaymentRejected events trigger a stock release; others are skipped.
     */
    @KafkaListener(
        topics       = "Payment.events",
        groupId      = "inventory-service",
        containerFactory = "kafkaListenerContainerFactory"
    )
    public void onPaymentEvent(String message, Acknowledgment ack) {
        try {
            String eventType = extractEventType(message);

            if (!"PaymentRejected".equals(eventType)) {
                log.debug("Ignoring Payment.events message with eventType={}", eventType);
                ack.acknowledge();
                return;
            }

            PaymentRejectedEventDto dto = objectMapper.readValue(message, PaymentRejectedEventDto.class);
            MDC.put("orderId",       dto.orderId());
            MDC.put("correlationId", dto.correlationId());

            log.info("Received PaymentRejected event. orderId={}, eventId={}", dto.orderId(), dto.eventId());

            inventoryService.processPaymentRejected(dto);

            ack.acknowledge();
            log.info("PaymentRejected processed and acknowledged. orderId={}", dto.orderId());

        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize Payment.events message — sending to DLT. error={}", e.getMessage());
            throw new IllegalArgumentException("Deserialization failure", e);
        } catch (Exception e) {
            log.error("Error processing PaymentRejected event — will retry. error={}", e.getMessage(), e);
            throw e;
        } finally {
            MDC.clear();
        }
    }

    // =========================================================================
    // Helper
    // =========================================================================

    /**
     * Extract the eventType field from a raw JSON string without full deserialization.
     * Returns "unknown" if the field is missing or the JSON is malformed.
     */
    private String extractEventType(String json) {
        try {
            return objectMapper.readTree(json).path("eventType").asText("unknown");
        } catch (JsonProcessingException e) {
            return "unknown";
        }
    }
}
