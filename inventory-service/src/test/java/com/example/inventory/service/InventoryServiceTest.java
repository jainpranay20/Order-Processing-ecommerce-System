package com.example.inventory.service;

import com.example.inventory.dto.OrderCreatedEventDto;
import com.example.inventory.dto.PaymentRejectedEventDto;
import com.example.inventory.entity.Inventory;
import com.example.inventory.entity.InventoryReservation;
import com.example.inventory.entity.ProcessedEvent;
import com.example.inventory.entity.ReservationStatus;
import com.example.inventory.outbox.OutboxEvent;
import com.example.inventory.outbox.OutboxEventRepository;
import com.example.inventory.repository.InventoryRepository;
import com.example.inventory.repository.InventoryReservationRepository;
import com.example.inventory.repository.ProcessedEventRepository;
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

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Unit tests for InventoryService — no database, no Kafka, no Spring context.
 *
 * Covers:
 *  1. processOrderCreated → happy path saves OutboxEvent(InventoryReserved),
 *                           ProcessedEvent, and InventoryReservation
 *  2. processOrderCreated → duplicate eventId is skipped (idempotency)
 *  3. processOrderCreated → insufficient stock saves OutboxEvent(InventoryRejected)
 *  4. processPaymentRejected → releases reservation and saves OutboxEvent(InventoryReleased)
 */
@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock private InventoryRepository             inventoryRepository;
    @Mock private InventoryReservationRepository  reservationRepository;
    @Mock private ProcessedEventRepository        processedEventRepository;
    @Mock private OutboxEventRepository           outboxRepository;

    private InventoryService service;

    // -------------------------------------------------------------------------
    // Test fixtures
    // -------------------------------------------------------------------------

    private static final String ORDER_ID        = "order-001";
    private static final String CORRELATION_ID  = "corr-001";
    private static final String EVENT_ID        = "evt-001";

    @BeforeEach
    void setUp() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        service = new InventoryService(
            inventoryRepository,
            reservationRepository,
            processedEventRepository,
            outboxRepository,
            mapper
        );
        // Inject self-reference (normally done by Spring) so @Transactional helper
        // methods are reachable without a proxy in unit tests.
        service.setSelf(service);

        // Default: no duplicates
        when(processedEventRepository.existsByEventId(anyString())).thenReturn(false);

        // Repositories return their argument on save
        when(outboxRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(processedEventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(reservationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(inventoryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    // =========================================================================
    // 1. Happy path — InventoryReserved
    // =========================================================================

    @Test
    @DisplayName("processOrderCreated — saves OutboxEvent, ProcessedEvent, and Reservation when stock is sufficient")
    void processOrderCreated_happyPath_savesAllThreeRecords() throws Exception {
        // Given
        Inventory inv = buildInventory("PROD-A", 100);
        when(inventoryRepository.findByProductId("PROD-A")).thenReturn(Optional.of(inv));

        OrderCreatedEventDto event = buildOrderCreatedEvent(List.of(
            new OrderCreatedEventDto.ItemDto("PROD-A", 2, new BigDecimal("50.00"))
        ));

        // When
        service.processOrderCreated(event);

        // Then — outbox event written with correct type
        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository, times(1)).save(outboxCaptor.capture());
        OutboxEvent saved = outboxCaptor.getValue();
        assertThat(saved.getAggregateType()).isEqualTo("Inventory");
        assertThat(saved.getEventType()).isEqualTo("InventoryReserved");
        assertThat(saved.getAggregateId()).isEqualTo(ORDER_ID);
        assertThat(saved.getCorrelationId()).isEqualTo(CORRELATION_ID);
        assertThat(saved.getPayload()).contains("InventoryReserved");
        assertThat(saved.getPayload()).contains("PROD-A");

        // ProcessedEvent saved
        ArgumentCaptor<ProcessedEvent> peCaptor = ArgumentCaptor.forClass(ProcessedEvent.class);
        verify(processedEventRepository, times(1)).save(peCaptor.capture());
        assertThat(peCaptor.getValue().getEventId()).isEqualTo(EVENT_ID);

        // Reservation saved
        ArgumentCaptor<InventoryReservation> resCaptor = ArgumentCaptor.forClass(InventoryReservation.class);
        verify(reservationRepository, times(1)).save(resCaptor.capture());
        assertThat(resCaptor.getValue().getOrderId()).isEqualTo(ORDER_ID);
        assertThat(resCaptor.getValue().getStatus()).isEqualTo(ReservationStatus.RESERVED);
    }

    @Test
    @DisplayName("processOrderCreated — inventory available_quantity is decremented")
    void processOrderCreated_happyPath_decrementsAvailableQuantity() throws Exception {
        Inventory inv = buildInventory("PROD-A", 100);
        when(inventoryRepository.findByProductId("PROD-A")).thenReturn(Optional.of(inv));

        service.processOrderCreated(buildOrderCreatedEvent(List.of(
            new OrderCreatedEventDto.ItemDto("PROD-A", 5, new BigDecimal("10.00"))
        )));

        assertThat(inv.getAvailableQuantity()).isEqualTo(95);
        assertThat(inv.getReservedQuantity()).isEqualTo(5);
    }

    // =========================================================================
    // 2. Idempotency — duplicate eventId skipped
    // =========================================================================

    @Test
    @DisplayName("processOrderCreated — duplicate eventId is skipped without any writes")
    void processOrderCreated_duplicateEventId_skipped() {
        when(processedEventRepository.existsByEventId(EVENT_ID)).thenReturn(true);

        service.processOrderCreated(buildOrderCreatedEvent(List.of(
            new OrderCreatedEventDto.ItemDto("PROD-A", 1, new BigDecimal("10.00"))
        )));

        verifyNoInteractions(outboxRepository);
        verifyNoInteractions(reservationRepository);
        verifyNoInteractions(inventoryRepository);
        // save() on processedEventRepository should never be called (only existsBy was)
        verify(processedEventRepository, never()).save(any());
    }

    // =========================================================================
    // 3. Insufficient stock — InventoryRejected
    // =========================================================================

    @Test
    @DisplayName("processOrderCreated — saves InventoryRejected outbox event when stock is zero")
    void processOrderCreated_insufficientStock_savesRejectedEvent() throws Exception {
        // PROD-FAIL has 0 available stock
        Inventory inv = buildInventory("PROD-FAIL", 0);
        when(inventoryRepository.findByProductId("PROD-FAIL")).thenReturn(Optional.of(inv));

        OrderCreatedEventDto event = buildOrderCreatedEvent(List.of(
            new OrderCreatedEventDto.ItemDto("PROD-FAIL", 1, new BigDecimal("5.00"))
        ));

        service.processOrderCreated(event);

        // Outbox should contain InventoryRejected, not InventoryReserved
        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository, times(1)).save(captor.capture());
        assertThat(captor.getValue().getEventType()).isEqualTo("InventoryRejected");
        assertThat(captor.getValue().getPayload()).contains("InventoryRejected");
        assertThat(captor.getValue().getPayload()).contains("PROD-FAIL");

        // No reservation created
        verify(reservationRepository, never()).save(any());

        // ProcessedEvent still saved (idempotency record for the rejection path)
        verify(processedEventRepository, times(1)).save(any());
    }

    @Test
    @DisplayName("processOrderCreated — insufficient stock does NOT mutate inventory rows")
    void processOrderCreated_insufficientStock_doesNotMutateInventory() throws Exception {
        Inventory inv = buildInventory("PROD-FAIL", 0);
        when(inventoryRepository.findByProductId("PROD-FAIL")).thenReturn(Optional.of(inv));

        service.processOrderCreated(buildOrderCreatedEvent(List.of(
            new OrderCreatedEventDto.ItemDto("PROD-FAIL", 3, new BigDecimal("5.00"))
        )));

        // Inventory save must never be called on the rejection path
        verify(inventoryRepository, never()).save(any());
        // Quantities unchanged
        assertThat(inv.getAvailableQuantity()).isEqualTo(0);
        assertThat(inv.getReservedQuantity()).isEqualTo(0);
    }

    // =========================================================================
    // 4. processPaymentRejected — InventoryReleased
    // =========================================================================

    @Test
    @DisplayName("processPaymentRejected — releases RESERVED reservation and saves InventoryReleased outbox event")
    void processPaymentRejected_releasesReservationAndSavesOutbox() {
        InventoryReservation reservation = InventoryReservation.create(ORDER_ID, CORRELATION_ID);
        when(reservationRepository.findByOrderId(ORDER_ID)).thenReturn(Optional.of(reservation));

        PaymentRejectedEventDto event = new PaymentRejectedEventDto(
            "pay-evt-001", "PaymentRejected", ORDER_ID, CORRELATION_ID,
            "Card declined", Instant.now()
        );

        service.processPaymentRejected(event);

        // Reservation transitioned to RELEASED
        ArgumentCaptor<InventoryReservation> resCaptor = ArgumentCaptor.forClass(InventoryReservation.class);
        verify(reservationRepository, times(1)).save(resCaptor.capture());
        assertThat(resCaptor.getValue().getStatus()).isEqualTo(ReservationStatus.RELEASED);

        // Outbox event is InventoryReleased
        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository, times(1)).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getEventType()).isEqualTo("InventoryReleased");
        assertThat(outboxCaptor.getValue().getAggregateId()).isEqualTo(ORDER_ID);

        // ProcessedEvent saved
        verify(processedEventRepository, times(1)).save(any());
    }

    @Test
    @DisplayName("processPaymentRejected — duplicate eventId is skipped")
    void processPaymentRejected_duplicateEventId_skipped() {
        when(processedEventRepository.existsByEventId("pay-evt-dup")).thenReturn(true);

        PaymentRejectedEventDto event = new PaymentRejectedEventDto(
            "pay-evt-dup", "PaymentRejected", ORDER_ID, CORRELATION_ID,
            "Card declined", Instant.now()
        );

        service.processPaymentRejected(event);

        verifyNoInteractions(outboxRepository);
        verifyNoInteractions(reservationRepository);
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("processPaymentRejected — no-op when no RESERVED reservation exists")
    void processPaymentRejected_noReservation_noOp() {
        when(reservationRepository.findByOrderId(ORDER_ID)).thenReturn(Optional.empty());

        PaymentRejectedEventDto event = new PaymentRejectedEventDto(
            "pay-evt-002", "PaymentRejected", ORDER_ID, CORRELATION_ID,
            "Card declined", Instant.now()
        );

        service.processPaymentRejected(event);

        // Reservation never saved because there was nothing to release
        verify(reservationRepository, never()).save(any());
        // But ProcessedEvent IS saved so we don't re-process
        verify(processedEventRepository, times(1)).save(any());
        // No outbox event
        verifyNoInteractions(outboxRepository);
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private OrderCreatedEventDto buildOrderCreatedEvent(List<OrderCreatedEventDto.ItemDto> items) {
        return new OrderCreatedEventDto(
            EVENT_ID,
            "OrderCreated",
            ORDER_ID,
            CORRELATION_ID,
            "customer-1",
            new BigDecimal("100.00"),
            items,
            Instant.now()
        );
    }

    /**
     * Builds an Inventory entity using reflection to bypass the protected constructor
     * and set private fields — avoids adding test-only constructors to production code.
     */
    private Inventory buildInventory(String productId, int availableQty) throws Exception {
        Inventory inv = createViaReflection(Inventory.class);
        setField(inv, "id",                UUID.randomUUID());
        setField(inv, "productId",         productId);
        setField(inv, "productName",       "Test Product");
        setField(inv, "availableQuantity", availableQty);
        setField(inv, "reservedQuantity",  0);
        setField(inv, "updatedAt",         Instant.now());
        return inv;
    }

    private <T> T createViaReflection(Class<T> clazz) throws Exception {
        var constructor = clazz.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    private void setField(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }
}
