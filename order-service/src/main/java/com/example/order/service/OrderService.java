package com.example.order.service;

import com.example.order.dto.CreateOrderRequest;
import com.example.order.dto.OrderResponse;
import com.example.order.entity.Order;
import com.example.order.entity.OrderItem;
import com.example.order.entity.OrderStatus;
import com.example.order.event.OrderCreatedEvent;
import com.example.order.exception.OrderNotFoundException;
import com.example.order.outbox.OutboxEvent;
import com.example.order.outbox.OutboxEventRepository;
import com.example.order.repository.OrderRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Core order business logic.
 *
 * ─────────────────────────────────────────────────────────────────
 * THE TRANSACTIONAL OUTBOX IN ACTION
 * ─────────────────────────────────────────────────────────────────
 * createOrder() is annotated @Transactional.
 *
 * Spring's transaction proxy:
 *   1. Opens a JDBC connection, sets autoCommit=false
 *   2. Binds the connection to the current thread (TransactionSynchronizationManager)
 *   3. orderRepository.save(order)     → uses the SAME connection
 *   4. outboxRepository.save(event)    → uses the SAME connection
 *   5. Method returns → Spring calls connection.commit()
 *   6. Both rows are now durable and visible to other transactions
 *
 * If any exception is thrown:
 *   → Spring calls connection.rollback()
 *   → Neither the order row nor the outbox row is visible
 *   → Debezium never sees a WAL entry → Kafka never gets an event
 *
 * This is the entire value of the pattern.
 * ─────────────────────────────────────────────────────────────────
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    public OrderService(OrderRepository orderRepository,
                        OutboxEventRepository outboxRepository,
                        ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.outboxRepository = outboxRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * Creates an order and writes an OrderCreated outbox event — atomically.
     *
     * Both the order row and the outbox_events row are committed together.
     * Debezium reads the outbox row from WAL and publishes to Kafka.
     */
    @Transactional
    public OrderResponse createOrder(CreateOrderRequest request) {
        // Build the order
        BigDecimal total = request.items().stream()
            .map(i -> i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())))
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        Order order = Order.create(request.correlationId(), request.customerId(), total);

        for (CreateOrderRequest.OrderItemDto item : request.items()) {
            order.addItem(OrderItem.of(item.productId(), item.quantity(), item.unitPrice()));
        }

        // Persist the order — WRITE 1 into this transaction
        orderRepository.save(order);

        // Build the event payload
        OrderCreatedEvent event = OrderCreatedEvent.of(
            order.getId(),
            order.getCorrelationId(),
            order.getCustomerId(),
            order.getTotalAmount(),
            request.items().stream()
                .map(i -> new OrderCreatedEvent.OrderItemDto(i.productId(), i.quantity(), i.unitPrice()))
                .toList()
        );

        // Persist the outbox event — WRITE 2 into the SAME transaction
        OutboxEvent outbox = OutboxEvent.of(
            "Order",                        // → routes to "Order.events" topic
            order.getId().toString(),       // → becomes Kafka message KEY
            "OrderCreated",
            toJson(event),
            order.getCorrelationId()
        );
        outboxRepository.save(outbox);

        MDC.put("orderId", order.getId().toString());
        MDC.put("correlationId", order.getCorrelationId());
        log.info("Order created: orderId={}, status={}, outboxEventId={}",
            order.getId(), order.getStatus(), outbox.getId());

        // @Transactional proxy calls connection.commit() here
        // Both rows become durable simultaneously
        return OrderResponse.from(order);
    }

    @Transactional
    public void updateOrderStatus(UUID orderId, OrderStatus newStatus) {
        Order order = orderRepository.findById(orderId)
            .orElseThrow(() -> new OrderNotFoundException(orderId));

        order.transitionTo(newStatus);
        orderRepository.save(order);

        MDC.put("orderId", orderId.toString());
        log.info("Order status updated: orderId={}, newStatus={}", orderId, newStatus);
    }

    @Transactional
    public void processStatusEvent(String eventType, String orderIdValue) {
        UUID orderId = UUID.fromString(orderIdValue);
        Order order = orderRepository.findById(orderId)
            .orElseThrow(() -> new OrderNotFoundException(orderId));

        OrderStatus before = order.getStatus();
        switch (eventType) {
            case "InventoryReserved" -> transitionIfAllowed(order, OrderStatus.CONFIRMED);
            case "InventoryRejected" -> transitionIfAllowed(order, OrderStatus.INVENTORY_FAILED);
            case "PaymentAuthorized" -> {
                transitionIfAllowed(order, OrderStatus.CONFIRMED);
                transitionIfAllowed(order, OrderStatus.PAID);
            }
            case "PaymentRejected" -> {
                transitionIfAllowed(order, OrderStatus.CONFIRMED);
                transitionIfAllowed(order, OrderStatus.PAYMENT_FAILED);
            }
            case "InventoryReleased" -> {
                transitionIfAllowed(order, OrderStatus.CONFIRMED);
                transitionIfAllowed(order, OrderStatus.PAYMENT_FAILED);
                transitionIfAllowed(order, OrderStatus.CANCELLED);
            }
            default -> {
                log.debug("Ignoring unsupported order status eventType={}", eventType);
                return;
            }
        }

        if (order.getStatus() != before) {
            orderRepository.save(order);
            log.info("Order status updated from {} to {} for orderId={}",
                before, order.getStatus(), orderId);
        } else {
            log.info("Ignoring duplicate or stale {} event for orderId={} at status={}",
                eventType, orderId, before);
        }
    }

    private void transitionIfAllowed(Order order, OrderStatus next) {
        if (order.getStatus().canTransitionTo(next)) {
            order.transitionTo(next);
        }
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID orderId) {
        Order order = orderRepository.findById(orderId)
            .orElseThrow(() -> new OrderNotFoundException(orderId));
        return OrderResponse.from(order);
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize event to JSON", e);
        }
    }
}
