-- V1__create_notification_schema.sql
-- =============================================================================
-- Notification Service database schema
-- =============================================================================

-- =============================================================================
-- notifications
-- One row per recorded business event (human-readable audit trail).
-- =============================================================================
CREATE TABLE notifications (
    id              UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id        VARCHAR(100)  NOT NULL,
    correlation_id  VARCHAR(100),
    event_type      VARCHAR(100)  NOT NULL,
    message         TEXT          NOT NULL,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- =============================================================================
-- processed_events
-- Consumer-side idempotency table. UNIQUE on event_id enforces at-most-once
-- processing of each incoming Kafka event.
-- =============================================================================
CREATE TABLE processed_events (
    id            UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id      VARCHAR(100)  UNIQUE NOT NULL,
    event_type    VARCHAR(100)  NOT NULL,
    processed_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX idx_notifications_order_id ON notifications(order_id);
