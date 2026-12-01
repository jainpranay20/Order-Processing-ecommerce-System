-- V1__create_orders_schema.sql
-- =============================================================================
-- Order Service database schema
-- =============================================================================

CREATE TABLE orders (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    correlation_id   VARCHAR(100) NOT NULL,
    customer_id      VARCHAR(100) NOT NULL,
    status           VARCHAR(50)  NOT NULL DEFAULT 'PENDING',
    total_amount     NUMERIC(12,2) NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE order_items (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id    UUID        NOT NULL REFERENCES orders(id),
    product_id  VARCHAR(100) NOT NULL,
    quantity    INT          NOT NULL CHECK (quantity > 0),
    unit_price  NUMERIC(12,2) NOT NULL
);

-- =============================================================================
-- Outbox table
--
-- WHY THIS TABLE EXISTS:
--   Application writes an event here in the SAME transaction as the order.
--   Debezium reads changes to this table from the PostgreSQL WAL and
--   publishes them to Kafka. The application never calls Kafka directly.
--
-- FIELD EXPLANATION:
--   id             — stable event ID; consumers use this for idempotency
--   aggregate_type — Debezium routes to topic "{aggregate_type}.events"
--   aggregate_id   — becomes the Kafka message KEY (same order → same partition → ordering)
--   event_type     — what happened; consumers filter on this
--   payload        — full event JSON; self-contained (no cross-service DB reads)
--   correlation_id — trace a request across all services
--   created_at     — when the event was created
-- =============================================================================
CREATE TABLE outbox_events (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_type   VARCHAR(100) NOT NULL,
    aggregate_id     VARCHAR(100) NOT NULL,
    event_type       VARCHAR(100) NOT NULL,
    payload          JSONB        NOT NULL,
    correlation_id   VARCHAR(100),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX idx_outbox_created_at  ON outbox_events(created_at);
CREATE INDEX idx_outbox_aggregate   ON outbox_events(aggregate_type, aggregate_id);
CREATE INDEX idx_orders_correlation ON orders(correlation_id);
CREATE INDEX idx_orders_status      ON orders(status);
