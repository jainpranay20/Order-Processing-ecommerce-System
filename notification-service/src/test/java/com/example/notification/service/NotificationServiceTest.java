package com.example.notification.service;

import com.example.notification.dto.NotificationResponse;
import com.example.notification.entity.Notification;
import com.example.notification.entity.ProcessedEvent;
import com.example.notification.repository.NotificationRepository;
import com.example.notification.repository.ProcessedEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for NotificationService — no database, no Kafka, no Spring context.
 */
@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock private NotificationRepository   notificationRepository;
    @Mock private ProcessedEventRepository processedEventRepository;

    private NotificationService service;

    private static final String EVENT_ID       = "evt-001";
    private static final String ORDER_ID       = "order-001";
    private static final String CORRELATION_ID = "corr-001";

    @BeforeEach
    void setUp() {
        service = new NotificationService(notificationRepository, processedEventRepository);
    }

    @Test
    @DisplayName("recordNotification — saves notification and processed event")
    void recordNotification_savesNotificationAndProcessedEvent() {
        when(processedEventRepository.existsByEventId(EVENT_ID)).thenReturn(false);

        service.recordNotification(EVENT_ID, "OrderCreated", ORDER_ID, CORRELATION_ID, "Order created");

        ArgumentCaptor<Notification> nCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(1)).save(nCaptor.capture());
        Notification n = nCaptor.getValue();
        assertThat(n.getOrderId()).isEqualTo(ORDER_ID);
        assertThat(n.getCorrelationId()).isEqualTo(CORRELATION_ID);
        assertThat(n.getEventType()).isEqualTo("OrderCreated");
        assertThat(n.getMessage()).isEqualTo("Order created");

        ArgumentCaptor<ProcessedEvent> peCaptor = ArgumentCaptor.forClass(ProcessedEvent.class);
        verify(processedEventRepository, times(1)).save(peCaptor.capture());
        assertThat(peCaptor.getValue().getEventId()).isEqualTo(EVENT_ID);
        assertThat(peCaptor.getValue().getEventType()).isEqualTo("OrderCreated");
    }

    @Test
    @DisplayName("recordNotification — skips duplicate eventId (idempotency)")
    void recordNotification_duplicateEventId_skipped() {
        when(processedEventRepository.existsByEventId(EVENT_ID)).thenReturn(true);

        service.recordNotification(EVENT_ID, "OrderCreated", ORDER_ID, CORRELATION_ID, "Order created");

        verifyNoInteractions(notificationRepository);
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("getNotifications — returns all notifications for orderId")
    void getNotifications_returnsAllForOrder() {
        when(notificationRepository.findByOrderId(ORDER_ID)).thenReturn(List.of(
            Notification.of(ORDER_ID, CORRELATION_ID, "OrderCreated", "Order created"),
            Notification.of(ORDER_ID, CORRELATION_ID, "PaymentAuthorized", "Payment authorized")
        ));

        List<NotificationResponse> result = service.getNotifications(ORDER_ID);

        assertThat(result).hasSize(2);
        assertThat(result).extracting(NotificationResponse::eventType)
            .containsExactly("OrderCreated", "PaymentAuthorized");
        assertThat(result).allMatch(r -> r.orderId().equals(ORDER_ID));
    }
}
