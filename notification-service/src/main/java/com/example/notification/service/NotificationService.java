package com.example.notification.service;

import com.example.notification.dto.NotificationResponse;
import com.example.notification.entity.Notification;
import com.example.notification.entity.ProcessedEvent;
import com.example.notification.repository.NotificationRepository;
import com.example.notification.repository.ProcessedEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Records human-readable notifications for business events.
 * Notification and ProcessedEvent are written in one transaction.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository   notificationRepository;
    private final ProcessedEventRepository processedEventRepository;

    public NotificationService(NotificationRepository notificationRepository,
                                ProcessedEventRepository processedEventRepository) {
        this.notificationRepository   = notificationRepository;
        this.processedEventRepository = processedEventRepository;
    }

    @Transactional
    public void recordNotification(String eventId, String eventType, String orderId,
                                    String correlationId, String message) {
        MDC.put("orderId", orderId);
        MDC.put("correlationId", correlationId);

        // 1. Idempotency check
        if (processedEventRepository.existsByEventId(eventId)) {
            log.info("Duplicate event — skipping. eventId={}, eventType={}", eventId, eventType);
            return;
        }

        // 2. Save notification
        notificationRepository.save(Notification.of(orderId, correlationId, eventType, message));

        // 3. Save processed-event record
        processedEventRepository.save(ProcessedEvent.of(eventId, eventType));

        log.info("NOTIFICATION [{}] orderId={} — {}", eventType, orderId, message);
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> getNotifications(String orderId) {
        return notificationRepository.findByOrderId(orderId).stream()
            .map(n -> new NotificationResponse(
                n.getId(), n.getOrderId(), n.getEventType(), n.getMessage(), n.getCreatedAt()))
            .toList();
    }
}
