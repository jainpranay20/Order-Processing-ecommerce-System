package com.example.order.messaging;

import com.example.order.dto.OrderStatusEventDto;
import com.example.order.service.OrderService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
public class OrderEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderEventConsumer.class);

    private final OrderService orderService;
    private final ObjectMapper objectMapper;

    public OrderEventConsumer(OrderService orderService, ObjectMapper objectMapper) {
        this.orderService = orderService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(
        topics = {"Inventory.events", "Payment.events"},
        groupId = "order-service",
        containerFactory = "kafkaListenerContainerFactory"
    )
    public void onEvent(String message, Acknowledgment ack) {
        try {
            OrderStatusEventDto event = objectMapper.readValue(message, OrderStatusEventDto.class);
            MDC.put("orderId", event.orderId());
            MDC.put("correlationId", event.correlationId());

            if (!isOrderStatusEvent(event.eventType())) {
                log.debug("Ignoring event with eventType={}", event.eventType());
                ack.acknowledge();
                return;
            }

            orderService.processStatusEvent(event.eventType(), event.orderId());
            ack.acknowledge();
            log.info("Processed {} event for orderId={}", event.eventType(), event.orderId());
        } catch (JsonProcessingException e) {
            log.error("Failed to deserialize order status event — sending to DLT. error={}", e.getMessage());
            throw new IllegalArgumentException("Deserialization failure", e);
        } catch (Exception e) {
            log.error("Error processing order status event — will retry. error={}", e.getMessage(), e);
            throw e;
        } finally {
            MDC.clear();
        }
    }

    private boolean isOrderStatusEvent(String eventType) {
        return switch (eventType == null ? "" : eventType) {
            case "InventoryReserved", "InventoryRejected", "PaymentAuthorized",
                 "PaymentRejected", "InventoryReleased" -> true;
            default -> false;
        };
    }
}
