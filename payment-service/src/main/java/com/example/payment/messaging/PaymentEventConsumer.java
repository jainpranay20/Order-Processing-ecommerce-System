package com.example.payment.messaging;

import com.example.payment.dto.InventoryReservedEventDto;
import com.example.payment.service.PaymentService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Kafka consumer for the Payment Service.
 *
 * Listens on Inventory.events and processes only InventoryReserved events.
 * All other event types are acknowledged and skipped so they don't block the partition.
 *
 * Acknowledgement (MANUAL_IMMEDIATE): ack only after successful processing; on
 * exception the DefaultErrorHandler in KafkaConfig retries, then publishes to the DLT.
 */
@Component
public class PaymentEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventConsumer.class);

    private final PaymentService paymentService;
    private final ObjectMapper   objectMapper;

    public PaymentEventConsumer(PaymentService paymentService, ObjectMapper objectMapper) {
        this.paymentService = paymentService;
        this.objectMapper   = objectMapper;
    }

    @KafkaListener(
        topics           = "Inventory.events",
        groupId          = "payment-service",
        containerFactory = "kafkaListenerContainerFactory"
    )
    public void onInventoryEvent(String message, Acknowledgment ack) {
        try {
            String eventType = extractEventType(message);

            if (!"InventoryReserved".equals(eventType)) {
                log.debug("Ignoring Inventory.events message with eventType={}", eventType);
                ack.acknowledge();
                return;
            }

            InventoryReservedEventDto dto = objectMapper.readValue(message, InventoryReservedEventDto.class);
            MDC.put("orderId",       dto.orderId());
            MDC.put("correlationId", dto.correlationId());

            log.info("Received InventoryReserved event. orderId={}, eventId={}", dto.orderId(), dto.eventId());

            paymentService.processInventoryReserved(dto);

            ack.acknowledge();
            log.info("InventoryReserved processed and acknowledged. orderId={}", dto.orderId());

        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize Inventory.events message — sending to DLT. error={}", e.getMessage());
            throw new IllegalArgumentException("Deserialization failure", e);
        } catch (Exception e) {
            log.error("Error processing InventoryReserved event — will retry. error={}", e.getMessage(), e);
            throw e;
        } finally {
            MDC.clear();
        }
    }

    private String extractEventType(String json) {
        try {
            return objectMapper.readTree(json).path("eventType").asText("unknown");
        } catch (JsonProcessingException e) {
            return "unknown";
        }
    }
}
