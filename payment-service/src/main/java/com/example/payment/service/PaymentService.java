package com.example.payment.service;

import com.example.payment.dto.InventoryReservedEventDto;
import com.example.payment.dto.PaymentResponse;
import com.example.payment.entity.Payment;
import com.example.payment.entity.ProcessedEvent;
import com.example.payment.event.PaymentAuthorizedEvent;
import com.example.payment.event.PaymentRejectedEvent;
import com.example.payment.exception.PaymentNotFoundException;
import com.example.payment.outbox.OutboxEvent;
import com.example.payment.outbox.OutboxEventRepository;
import com.example.payment.repository.PaymentRepository;
import com.example.payment.repository.ProcessedEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Core payment business logic.
 *
 * Payment, ProcessedEvent and OutboxEvent are written in ONE transaction
 * (transactional outbox). Debezium publishes the outbox row to "Payment.events".
 *
 * Deterministic rejection rule (for testing the saga's compensation path):
 *   orderId OR correlationId contains "REJECT" → PaymentRejected
 *   otherwise                                  → PaymentAuthorized
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    static final String REJECT_MARKER     = "REJECT";
    static final String REJECTION_REASON  = "Payment declined: test rejection rule matched";

    private final PaymentRepository        paymentRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final OutboxEventRepository    outboxRepository;
    private final ObjectMapper             objectMapper;

    public PaymentService(PaymentRepository paymentRepository,
                           ProcessedEventRepository processedEventRepository,
                           OutboxEventRepository outboxRepository,
                           ObjectMapper objectMapper) {
        this.paymentRepository        = paymentRepository;
        this.processedEventRepository = processedEventRepository;
        this.outboxRepository         = outboxRepository;
        this.objectMapper             = objectMapper;
    }

    @Transactional
    public void processInventoryReserved(InventoryReservedEventDto event) {
        MDC.put("orderId", event.orderId());
        MDC.put("correlationId", event.correlationId());

        // 1. Idempotency check
        if (processedEventRepository.existsByEventId(event.eventId())) {
            log.info("Duplicate InventoryReserved event — skipping. eventId={}", event.eventId());
            return;
        }

        // 2. Payment already exists for this order → skip
        if (paymentRepository.findByOrderId(event.orderId()).isPresent()) {
            log.info("Payment already exists for orderId={} — skipping", event.orderId());
            return;
        }

        BigDecimal amount = calculateAmount(event.items());

        // 3 + 4. Decide and create the payment
        boolean reject = containsRejectMarker(event.orderId()) || containsRejectMarker(event.correlationId());

        String outboxEventType;
        String payload;
        if (reject) {
            log.info("Rejecting payment for orderId={}, amount={}", event.orderId(), amount);
            paymentRepository.save(Payment.reject(
                event.orderId(), event.correlationId(), amount, REJECTION_REASON));
            outboxEventType = "PaymentRejected";
            payload = toJson(PaymentRejectedEvent.of(
                event.orderId(), event.correlationId(), amount, REJECTION_REASON));
        } else {
            log.info("Authorizing payment for orderId={}, amount={}", event.orderId(), amount);
            paymentRepository.save(Payment.authorize(event.orderId(), event.correlationId(), amount));
            outboxEventType = "PaymentAuthorized";
            payload = toJson(PaymentAuthorizedEvent.of(event.orderId(), event.correlationId(), amount));
        }

        // 5. Idempotency record
        processedEventRepository.save(ProcessedEvent.of(event.eventId(), event.eventType()));

        // 6. Outbox event (same transaction)
        outboxRepository.save(OutboxEvent.of(
            "Payment",
            event.orderId(),
            outboxEventType,
            payload,
            event.correlationId()
        ));

        log.info("{} outbox event written for orderId={}", outboxEventType, event.orderId());
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(String orderId) {
        Payment p = paymentRepository.findByOrderId(orderId)
            .orElseThrow(() -> new PaymentNotFoundException(orderId));
        return new PaymentResponse(
            p.getId(),
            p.getOrderId(),
            p.getStatus(),
            p.getAmount(),
            p.getRejectionReason(),
            p.getCreatedAt()
        );
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static boolean containsRejectMarker(String value) {
        return value != null && value.contains(REJECT_MARKER);
    }

    /** Sum of quantity × unitPrice over all reserved items. */
    private static BigDecimal calculateAmount(List<InventoryReservedEventDto.ItemDto> items) {
        if (items == null) {
            return BigDecimal.ZERO.setScale(2);
        }
        return items.stream()
            .filter(i -> i.unitPrice() != null)
            .map(i -> i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())))
            .reduce(BigDecimal.ZERO, BigDecimal::add)
            .setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize event to JSON", e);
        }
    }
}
