-- V1__create_payment_schema.sql
-- =============================================================================
-- Payment Service database schema
-- =============================================================================

-- =============================================================================
-- payments
-- One row per order. UNIQUE on order_id prevents duplicate payments for the
-- same order (idempotency at the DB level in addition to processed_events).
-- =============================================================================
CREATE TABLE payments (
    id                UUID           PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id          VARCHAR(100)   UNIQUE NOT NULL,
    correlation_id    VARCHAR(100),
    amount            NUMERIC(12,2)  NOT NULL,
    status            VARCHAR(50)    NOT NULL,          -- AUTHORIZED, REJECTED
    rejection_reason  VARCHAR(200),
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now()
);

-- =============================================================================
-- outbox_events
-- Written in the SAME transaction as the payment row. Debezium reads changes
-- from the WAL and routes them to the "{aggregate_type}.events" topic.
-- =============================================================================
CREATE TABLE outbox_events (
    id               UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_type   VARCHAR(100)  NOT NULL,
    aggregate_id     VARCHAR(100)  NOT NULL,
    event_type       VARCHAR(100)  NOT NULL,
    payload          JSONB         NOT NULL,
    correlation_id   VARCHAR(100),
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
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

-- Indexes
CREATE INDEX idx_outbox_created_at          ON outbox_events(created_at);
CREATE INDEX idx_outbox_aggregate           ON outbox_events(aggregate_type, aggregate_id);
