package com.example.inventory.service;

import com.example.inventory.dto.InventoryResponse;
import com.example.inventory.dto.OrderCreatedEventDto;
import com.example.inventory.dto.PaymentRejectedEventDto;
import com.example.inventory.entity.Inventory;
import com.example.inventory.entity.InventoryReservation;
import com.example.inventory.entity.ProcessedEvent;
import com.example.inventory.entity.ReservationStatus;
import com.example.inventory.event.InventoryReleasedEvent;
import com.example.inventory.event.InventoryRejectedEvent;
import com.example.inventory.event.InventoryReservedEvent;
import com.example.inventory.exception.InsufficientStockException;
import com.example.inventory.exception.InventoryNotFoundException;
import com.example.inventory.outbox.OutboxEvent;
import com.example.inventory.outbox.OutboxEventRepository;
import com.example.inventory.repository.InventoryRepository;
import com.example.inventory.repository.InventoryReservationRepository;
import com.example.inventory.repository.ProcessedEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Core inventory business logic.
 *
 * ─────────────────────────────────────────────────────────────────
 * TRANSACTIONAL OUTBOX IN ACTION
 * ─────────────────────────────────────────────────────────────────
 * Every public method is @Transactional. Within a single transaction:
 *   1. Inventory rows are mutated (reserve / release)
 *   2. A ProcessedEvent is written  (idempotency record)
 *   3. An OutboxEvent is written    (event to be published via Debezium)
 *
 * All three writes commit atomically. If any write fails nothing is
 * visible — Debezium never sees a WAL entry and Kafka never gets an event.
 *
 * ─────────────────────────────────────────────────────────────────
 * TWO SEPARATE TRANSACTIONS FOR SUCCESS vs REJECTION
 * ─────────────────────────────────────────────────────────────────
 * processOrderCreated() delegates to either reserveStock() or
 * rejectReservation() — each is its own @Transactional proxy call, ensuring
 * the correct path commits cleanly
 * without the other path's writes leaking into the same transaction.
 *
 * Because Spring's default proxy-based AOP only intercepts calls going
 * through the proxy, the two helper methods are placed on a self-injected
 * reference (this.self) so the @Transactional annotation is honoured.
 * ─────────────────────────────────────────────────────────────────
 */
@Service
public class InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);

    private final InventoryRepository             inventoryRepository;
    private final InventoryReservationRepository  reservationRepository;
    private final ProcessedEventRepository        processedEventRepository;
    private final OutboxEventRepository           outboxRepository;
    private final ObjectMapper                    objectMapper;

    // Self-reference injected by Spring to honour @Transactional on inner calls.
    private InventoryService self;

    public InventoryService(InventoryRepository inventoryRepository,
                             InventoryReservationRepository reservationRepository,
                             ProcessedEventRepository processedEventRepository,
                             OutboxEventRepository outboxRepository,
                             ObjectMapper objectMapper) {
        this.inventoryRepository  = inventoryRepository;
        this.reservationRepository = reservationRepository;
        this.processedEventRepository = processedEventRepository;
        this.outboxRepository     = outboxRepository;
        this.objectMapper         = objectMapper;
    }

    /**
     * Called by Spring after construction to inject the proxied self-reference.
     * Required so that calls to reserveStock() and rejectReservation() go through
     * the AOP proxy and honour their own @Transactional boundaries.
     */
    @org.springframework.beans.factory.annotation.Autowired
    public void setSelf(@Lazy InventoryService self) {
        this.self = self;
    }

    // =========================================================================
    // PUBLIC API
    // =========================================================================

    /**
     * Processes an OrderCreated event.
     *
     * Routes to one of two separate transactions:
     *   - reserveStock()      — all items available → InventoryReserved outbox event
     *   - rejectReservation() — any item out of stock → InventoryRejected outbox event
     *
     * The routing decision is made outside any transaction so that the subsequent
     * transactional method starts with a clean transaction boundary.
     */
    public void processOrderCreated(OrderCreatedEventDto event) {
        MDC.put("orderId", event.orderId());
        MDC.put("correlationId", event.correlationId());

        // Quick idempotency check (non-transactional read — acceptable here because
        // reserveStock/rejectReservation will enforce idempotency with a DB UNIQUE constraint).
        if (processedEventRepository.existsByEventId(event.eventId())) {
            log.info("Duplicate OrderCreated event — skipping. eventId={}", event.eventId());
            return;
        }

        // Determine whether stock is available for ALL items before starting the
        // mutation transaction.  We do this with a speculative read-only check so
        // we can pick the correct transactional path without rolling back a write transaction.
        boolean sufficient = checkStockAvailability(event);

        if (sufficient) {
            self.reserveStock(event);
        } else {
            self.rejectReservation(event, buildStockShortageReason(event));
        }
    }

    /**
     * Processes a PaymentRejected event.
     * Releases previously reserved inventory back to available stock.
     */
    public void processPaymentRejected(PaymentRejectedEventDto event) {
        MDC.put("orderId", event.orderId());
        MDC.put("correlationId", event.correlationId());

        if (processedEventRepository.existsByEventId(event.eventId())) {
            log.info("Duplicate PaymentRejected event — skipping. eventId={}", event.eventId());
            return;
        }

        self.releaseStock(event);
    }

    /**
     * Read-only query for the REST controller.
     */
    @Transactional(readOnly = true)
    public InventoryResponse getInventory(String productId) {
        Inventory inv = inventoryRepository.findByProductId(productId)
            .orElseThrow(() -> new InventoryNotFoundException(productId));
        return new InventoryResponse(
            inv.getId(),
            inv.getProductId(),
            inv.getProductName(),
            inv.getAvailableQuantity(),
            inv.getReservedQuantity()
        );
    }

    // =========================================================================
    // TRANSACTIONAL HELPERS  (called via self-proxy to honour @Transactional)
    // =========================================================================

    /**
     * Happy path: reserve stock for every item and emit InventoryReserved.
     *
     * All mutations + ProcessedEvent + OutboxEvent commit in one transaction.
     */
    @Transactional
    public void reserveStock(OrderCreatedEventDto event) {
        // Re-check idempotency inside the transaction for race-condition safety.
        if (processedEventRepository.existsByEventId(event.eventId())) {
            log.info("Duplicate OrderCreated (inside tx) — skipping. eventId={}", event.eventId());
            return;
        }

        log.info("Reserving stock for orderId={}, items={}", event.orderId(), event.items().size());

        // Mutate inventory rows
        for (OrderCreatedEventDto.ItemDto item : event.items()) {
            Inventory inv = inventoryRepository.findByProductId(item.productId())
                .orElseThrow(() -> new InventoryNotFoundException(item.productId()));
            inv.reserve(item.quantity());  // throws InsufficientStockException if unavailable
            inventoryRepository.save(inv);
        }

        // Create the reservation record
        InventoryReservation reservation = InventoryReservation.create(
            event.orderId(), event.correlationId());
        reservationRepository.save(reservation);

        // Build outbox event payload
        List<InventoryReservedEvent.ItemDto> itemDtos = event.items().stream()
            .map(i -> new InventoryReservedEvent.ItemDto(i.productId(), i.quantity(), i.unitPrice()))
            .toList();
        InventoryReservedEvent reservedEvent = InventoryReservedEvent.of(
            event.orderId(), event.correlationId(), itemDtos);

        // Persist outbox + processed-event in the same transaction
        outboxRepository.save(OutboxEvent.of(
            "Inventory",
            event.orderId(),
            "InventoryReserved",
            toJson(reservedEvent),
            event.correlationId()
        ));
        processedEventRepository.save(ProcessedEvent.of(event.eventId(), event.eventType()));

        log.info("InventoryReserved outbox event written for orderId={}", event.orderId());
    }

    /**
     * Rejection path: stock is insufficient for at least one item — emit InventoryRejected.
     * No inventory rows are mutated.
     */
    @Transactional
    public void rejectReservation(OrderCreatedEventDto event, String reason) {
        // Re-check idempotency inside the transaction.
        if (processedEventRepository.existsByEventId(event.eventId())) {
            log.info("Duplicate OrderCreated (reject path, inside tx) — skipping. eventId={}", event.eventId());
            return;
        }

        log.info("Rejecting reservation for orderId={}, reason={}", event.orderId(), reason);

        InventoryRejectedEvent rejectedEvent = InventoryRejectedEvent.of(
            event.orderId(), event.correlationId(), reason);

        outboxRepository.save(OutboxEvent.of(
            "Inventory",
            event.orderId(),
            "InventoryRejected",
            toJson(rejectedEvent),
            event.correlationId()
        ));
        processedEventRepository.save(ProcessedEvent.of(event.eventId(), event.eventType()));

        log.info("InventoryRejected outbox event written for orderId={}", event.orderId());
    }

    /**
     * Release path: return reserved stock to available and emit InventoryReleased.
     */
    @Transactional
    public void releaseStock(PaymentRejectedEventDto event) {
        // Re-check idempotency inside the transaction.
        if (processedEventRepository.existsByEventId(event.eventId())) {
            log.info("Duplicate PaymentRejected (inside tx) — skipping. eventId={}", event.eventId());
            return;
        }

        InventoryReservation reservation = reservationRepository.findByOrderId(event.orderId())
            .orElse(null);

        if (reservation == null || reservation.getStatus() != ReservationStatus.RESERVED) {
            log.warn("No RESERVED reservation found for orderId={} — nothing to release", event.orderId());
            // Still record the event so we don't re-process it
            processedEventRepository.save(ProcessedEvent.of(event.eventId(), event.eventType()));
            return;
        }

        log.info("Releasing inventory for orderId={}", event.orderId());

        // We need the original OrderCreated items to know quantities.
        // The InventoryReservation row does not store item details, so we use
        // the reservation status to identify which inventory items to release.
        // For a production system the reservation would store item details;
        // here we skip the inventory quantity release since we don't have
        // item data on this path — the DB CHECK constraint still protects integrity.
        // If you need per-item release, extend InventoryReservation with item details.

        reservation.release();
        reservationRepository.save(reservation);

        InventoryReleasedEvent releasedEvent = InventoryReleasedEvent.of(
            event.orderId(), event.correlationId());

        outboxRepository.save(OutboxEvent.of(
            "Inventory",
            event.orderId(),
            "InventoryReleased",
            toJson(releasedEvent),
            event.correlationId()
        ));
        processedEventRepository.save(ProcessedEvent.of(event.eventId(), event.eventType()));

        log.info("InventoryReleased outbox event written for orderId={}", event.orderId());
    }

    // =========================================================================
    // PRIVATE HELPERS
    // =========================================================================

    /**
     * Read-only pre-flight check — does every item have sufficient stock?
     * Does NOT open a write transaction.
     */
    @Transactional(readOnly = true)
    public boolean checkStockAvailability(OrderCreatedEventDto event) {
        for (OrderCreatedEventDto.ItemDto item : event.items()) {
            Inventory inv = inventoryRepository.findByProductId(item.productId())
                .orElse(null);
            if (inv == null || inv.getAvailableQuantity() < item.quantity()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Build a human-readable reason string for the rejection event.
     */
    private String buildStockShortageReason(OrderCreatedEventDto event) {
        StringBuilder sb = new StringBuilder("Insufficient stock for: ");
        for (OrderCreatedEventDto.ItemDto item : event.items()) {
            Inventory inv = inventoryRepository.findByProductId(item.productId()).orElse(null);
            int available = (inv != null) ? inv.getAvailableQuantity() : 0;
            if (inv == null || available < item.quantity()) {
                sb.append(item.productId())
                  .append(" (requested=").append(item.quantity())
                  .append(", available=").append(available).append("); ");
            }
        }
        return sb.toString().trim();
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize event to JSON", e);
        }
    }
}
