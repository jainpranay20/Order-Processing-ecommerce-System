package com.example.payment.service;

import com.example.payment.dto.InventoryReservedEventDto;
import com.example.payment.dto.PaymentResponse;
import com.example.payment.entity.Payment;
import com.example.payment.entity.PaymentStatus;
import com.example.payment.entity.ProcessedEvent;
import com.example.payment.exception.PaymentNotFoundException;
import com.example.payment.outbox.OutboxEvent;
import com.example.payment.outbox.OutboxEventRepository;
import com.example.payment.repository.PaymentRepository;
import com.example.payment.repository.ProcessedEventRepository;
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
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for PaymentService — no database, no Kafka, no Spring context.
 */
@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock private PaymentRepository        paymentRepository;
    @Mock private ProcessedEventRepository processedEventRepository;
    @Mock private OutboxEventRepository    outboxRepository;

    private PaymentService service;

    private static final String ORDER_ID       = "order-001";
    private static final String CORRELATION_ID = "corr-001";
    private static final String EVENT_ID       = "evt-001";

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        service = new PaymentService(paymentRepository, processedEventRepository, outboxRepository, mapper);

        lenient().when(processedEventRepository.existsByEventId(anyString())).thenReturn(false);
        lenient().when(paymentRepository.findByOrderId(anyString())).thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("processInventoryReserved — authorizes payment for normal orderId")
    void processInventoryReserved_normalOrder_authorizesPayment() {
        service.processInventoryReserved(buildEvent(ORDER_ID, CORRELATION_ID));

        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository, times(1)).save(captor.capture());
        Payment saved = captor.getValue();
        assertThat(saved.getStatus()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(saved.getOrderId()).isEqualTo(ORDER_ID);
        assertThat(saved.getCorrelationId()).isEqualTo(CORRELATION_ID);
        assertThat(saved.getAmount()).isEqualByComparingTo("100.00");
        assertThat(saved.getRejectionReason()).isNull();

        ArgumentCaptor<ProcessedEvent> peCaptor = ArgumentCaptor.forClass(ProcessedEvent.class);
        verify(processedEventRepository, times(1)).save(peCaptor.capture());
        assertThat(peCaptor.getValue().getEventId()).isEqualTo(EVENT_ID);
    }

    @Test
    @DisplayName("processInventoryReserved — rejects payment for orderId containing REJECT")
    void processInventoryReserved_rejectOrderId_rejectsPayment() {
        service.processInventoryReserved(buildEvent("order-REJECT-001", CORRELATION_ID));

        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository, times(1)).save(captor.capture());
        Payment saved = captor.getValue();
        assertThat(saved.getStatus()).isEqualTo(PaymentStatus.REJECTED);
        assertThat(saved.getRejectionReason()).isNotBlank();
        verify(processedEventRepository, times(1)).save(any(ProcessedEvent.class));
    }

    @Test
    @DisplayName("processInventoryReserved — rejects payment for correlationId containing REJECT")
    void processInventoryReserved_rejectCorrelationId_rejectsPayment() {
        service.processInventoryReserved(buildEvent(ORDER_ID, "corr-REJECT-001"));

        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository, times(1)).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(PaymentStatus.REJECTED);
    }

    @Test
    @DisplayName("processInventoryReserved — duplicate eventId is skipped without any writes")
    void processInventoryReserved_duplicateEventId_skipped() {
        when(processedEventRepository.existsByEventId(EVENT_ID)).thenReturn(true);

        service.processInventoryReserved(buildEvent(ORDER_ID, CORRELATION_ID));

        verifyNoInteractions(paymentRepository);
        verifyNoInteractions(outboxRepository);
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("processInventoryReserved — skips when payment already exists for the order")
    void processInventoryReserved_paymentExists_skipped() {
        when(paymentRepository.findByOrderId(ORDER_ID))
            .thenReturn(Optional.of(Payment.authorize(ORDER_ID, CORRELATION_ID, new BigDecimal("1.00"))));

        service.processInventoryReserved(buildEvent(ORDER_ID, CORRELATION_ID));

        verify(paymentRepository, never()).save(any());
        verifyNoInteractions(outboxRepository);
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("processInventoryReserved — saves PaymentAuthorized outbox event on authorization")
    void processInventoryReserved_authorized_savesPaymentAuthorizedOutbox() {
        service.processInventoryReserved(buildEvent(ORDER_ID, CORRELATION_ID));

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository, times(1)).save(captor.capture());
        OutboxEvent saved = captor.getValue();
        assertThat(saved.getAggregateType()).isEqualTo("Payment");
        assertThat(saved.getAggregateId()).isEqualTo(ORDER_ID);
        assertThat(saved.getEventType()).isEqualTo("PaymentAuthorized");
        assertThat(saved.getCorrelationId()).isEqualTo(CORRELATION_ID);
        assertThat(saved.getPayload()).contains("PaymentAuthorized").contains(ORDER_ID);
    }

    @Test
    @DisplayName("processInventoryReserved — saves PaymentRejected outbox event on rejection")
    void processInventoryReserved_rejected_savesPaymentRejectedOutbox() {
        String rejectOrderId = "order-REJECT-002";

        service.processInventoryReserved(buildEvent(rejectOrderId, CORRELATION_ID));

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxRepository, times(1)).save(captor.capture());
        OutboxEvent saved = captor.getValue();
        assertThat(saved.getAggregateType()).isEqualTo("Payment");
        assertThat(saved.getAggregateId()).isEqualTo(rejectOrderId);
        assertThat(saved.getEventType()).isEqualTo("PaymentRejected");
        assertThat(saved.getPayload()).contains("PaymentRejected").contains("reason");
    }

    @Test
    @DisplayName("getPayment — returns mapped response")
    void getPayment_found_returnsResponse() {
        Payment payment = Payment.authorize(ORDER_ID, CORRELATION_ID, new BigDecimal("42.00"));
        when(paymentRepository.findByOrderId(ORDER_ID)).thenReturn(Optional.of(payment));

        PaymentResponse response = service.getPayment(ORDER_ID);

        assertThat(response.orderId()).isEqualTo(ORDER_ID);
        assertThat(response.status()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(response.amount()).isEqualByComparingTo("42.00");
    }

    @Test
    @DisplayName("getPayment — throws PaymentNotFoundException when missing")
    void getPayment_missing_throws() {
        assertThatThrownBy(() -> service.getPayment("missing"))
            .isInstanceOf(PaymentNotFoundException.class);
    }

    private InventoryReservedEventDto buildEvent(String orderId, String correlationId) {
        return new InventoryReservedEventDto(
            EVENT_ID,
            "InventoryReserved",
            orderId,
            correlationId,
            List.of(
                new InventoryReservedEventDto.ItemDto("PROD-A", 2, new BigDecimal("25.00")),
                new InventoryReservedEventDto.ItemDto("PROD-B", 1, new BigDecimal("50.00"))
            ),
            Instant.now()
        );
    }
}
