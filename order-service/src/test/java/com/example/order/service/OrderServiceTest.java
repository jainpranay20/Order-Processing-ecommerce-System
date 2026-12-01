package com.example.order.service;

import com.example.order.dto.CreateOrderRequest;
import com.example.order.dto.OrderResponse;
import com.example.order.entity.Order;
import com.example.order.entity.OrderStatus;
import com.example.order.outbox.OutboxEvent;
import com.example.order.outbox.OutboxEventRepository;
import com.example.order.repository.OrderRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for OrderService — no database, no Kafka, no Spring context.
 *
 * Verifies:
 *  - Order and outbox event are both saved in the same call
 *  - Outbox event has correct aggregate type, aggregate ID, and event type
 *  - Total amount is calculated correctly from items
 *  - Status starts as PENDING
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock private OrderRepository orderRepository;
    @Mock private OutboxEventRepository outboxRepository;

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        orderService = new OrderService(orderRepository, outboxRepository, mapper);
    }

    @Test
    @DisplayName("createOrder persists both order and outbox event")
    void createOrder_persistsBothOrderAndOutboxEvent() {
        CreateOrderRequest request = new CreateOrderRequest(
            "customer-1",
            "corr-001",
            List.of(new CreateOrderRequest.OrderItemDto("PROD-A", 2, new BigDecimal("100.00")))
        );

        OrderResponse response = orderService.createOrder(request);

        verify(orderRepository, times(1)).save(any(Order.class));
        verify(outboxRepository, times(1)).save(any(OutboxEvent.class));
        assertThat(response.status()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    @DisplayName("createOrder calculates total amount correctly")
    void createOrder_calculatesTotal() {
        CreateOrderRequest request = new CreateOrderRequest(
            "customer-1", "corr-002",
            List.of(
                new CreateOrderRequest.OrderItemDto("PROD-A", 2, new BigDecimal("100.00")),
                new CreateOrderRequest.OrderItemDto("PROD-B", 1, new BigDecimal("50.00"))
            )
        );

        OrderResponse response = orderService.createOrder(request);

        assertThat(response.totalAmount()).isEqualByComparingTo("250.00");
    }

    @Test
    @DisplayName("outbox event has correct aggregate type and event type")
    void createOrder_outboxEventHasCorrectFields() {
        CreateOrderRequest request = new CreateOrderRequest(
            "customer-1", "corr-003",
            List.of(new CreateOrderRequest.OrderItemDto("PROD-A", 1, new BigDecimal("99.00")))
        );

        orderService.createOrder(request);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository).save(captor.capture());

        OutboxEvent outbox = captor.getValue();
        assertThat(outbox.getAggregateType()).isEqualTo("Order");
        assertThat(outbox.getEventType()).isEqualTo("OrderCreated");
        assertThat(outbox.getCorrelationId()).isEqualTo("corr-003");
        assertThat(outbox.getAggregateId()).isNotBlank();
        assertThat(outbox.getPayload()).contains("OrderCreated");
        assertThat(outbox.getPayload()).contains("PROD-A");
    }

    @Test
    @DisplayName("outbox not saved when order save fails — transactional rollback")
    void createOrder_rollbackOnOrderSaveFailure() {
        when(orderRepository.save(any(Order.class)))
            .thenThrow(new RuntimeException("DB error"));

        CreateOrderRequest request = new CreateOrderRequest(
            "customer-1", "corr-004",
            List.of(new CreateOrderRequest.OrderItemDto("PROD-A", 1, new BigDecimal("10.00")))
        );

        assertThatThrownBy(() -> orderService.createOrder(request))
            .isInstanceOf(RuntimeException.class);

        // If orderRepository.save throws, outboxRepository.save is never called
        verify(outboxRepository, never()).save(any());
    }

    @Test
    @DisplayName("InventoryReserved confirms a pending order")
    void processStatusEvent_inventoryReservedConfirmsPendingOrder() {
        UUID orderId = UUID.randomUUID();
        Order order = Order.create("corr-status-inventory", "customer-1", new BigDecimal("10.00"));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

        orderService.processStatusEvent("InventoryReserved", orderId.toString());

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(orderRepository).save(order);
    }

    @Test
    @DisplayName("PaymentAuthorized advances a pending order to PAID")
    void processStatusEvent_paymentAuthorizedMarksPendingOrderPaid() {
        UUID orderId = UUID.randomUUID();
        Order order = Order.create("corr-status-001", "customer-1", new BigDecimal("10.00"));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

        orderService.processStatusEvent("PaymentAuthorized", orderId.toString());

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        verify(orderRepository).save(order);
    }

    @Test
    @DisplayName("PaymentAuthorized advances a confirmed order to PAID")
    void processStatusEvent_paymentAuthorizedMarksConfirmedOrderPaid() {
        UUID orderId = UUID.randomUUID();
        Order order = Order.create("corr-status-paid", "customer-1", new BigDecimal("10.00"));
        order.transitionTo(OrderStatus.CONFIRMED);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

        orderService.processStatusEvent("PaymentAuthorized", orderId.toString());

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        verify(orderRepository).save(order);
    }

    @Test
    @DisplayName("InventoryRejected advances a pending order to INVENTORY_FAILED")
    void processStatusEvent_inventoryRejectedFailsPendingOrder() {
        UUID orderId = UUID.randomUUID();
        Order order = Order.create("corr-status-002", "customer-1", new BigDecimal("10.00"));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

        orderService.processStatusEvent("InventoryRejected", orderId.toString());

        assertThat(order.getStatus()).isEqualTo(OrderStatus.INVENTORY_FAILED);
        verify(orderRepository).save(order);
    }

    @Test
    @DisplayName("PaymentRejected followed by InventoryReleased cancels the order")
    void processStatusEvent_paymentRejectionAndReleaseCancelOrder() {
        UUID orderId = UUID.randomUUID();
        Order order = Order.create("corr-status-003", "customer-1", new BigDecimal("10.00"));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

        orderService.processStatusEvent("PaymentRejected", orderId.toString());
        orderService.processStatusEvent("InventoryReleased", orderId.toString());

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(orderRepository, times(2)).save(order);
    }

    @Test
    @DisplayName("Duplicate PaymentAuthorized does not repeat the terminal transition")
    void processStatusEvent_duplicatePaymentAuthorizedIsIgnored() {
        UUID orderId = UUID.randomUUID();
        Order order = Order.create("corr-status-004", "customer-1", new BigDecimal("10.00"));
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));

        orderService.processStatusEvent("PaymentAuthorized", orderId.toString());
        orderService.processStatusEvent("PaymentAuthorized", orderId.toString());

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        verify(orderRepository, times(1)).save(order);
    }
}
