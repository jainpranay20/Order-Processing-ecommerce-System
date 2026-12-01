-- V1__create_inventory_schema.sql
-- =============================================================================
-- Inventory Service database schema
-- =============================================================================

-- =============================================================================
-- inventory
-- Tracks available and reserved stock per product.
-- availableQuantity + reservedQuantity = total physical stock.
-- The CHECK constraint prevents negative values at the DB level.
-- =============================================================================
CREATE TABLE inventory (
    id                  UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    product_id          VARCHAR(100)  UNIQUE NOT NULL,
    product_name        VARCHAR(200)  NOT NULL,
    available_quantity  INT           NOT NULL DEFAULT 0 CHECK (available_quantity >= 0),
    reserved_quantity   INT           NOT NULL DEFAULT 0 CHECK (reserved_quantity >= 0),
    updated_at          TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- =============================================================================
-- inventory_reservations
-- One row per order — tracks whether stock has been reserved or released.
-- UNIQUE on order_id prevents duplicate reservations for the same order
-- (idempotency at the DB level in addition to the processed_events check).
-- =============================================================================
CREATE TABLE inventory_reservations (
    id              UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id        VARCHAR(100)  UNIQUE NOT NULL,
    correlation_id  VARCHAR(100),
    status          VARCHAR(50)   NOT NULL,          -- RESERVED, RELEASED
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- =============================================================================
-- outbox_events
--
-- WHY THIS TABLE EXISTS:
--   Application writes an event here in the SAME transaction as the inventory
--   mutation. Debezium reads changes to this table from the PostgreSQL WAL and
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
-- Consumer-side idempotency table.
-- Before processing any incoming Kafka event the service checks this table.
-- If event_id already exists the event is a duplicate and is skipped.
-- UNIQUE constraint on event_id is the enforcement mechanism.
-- =============================================================================
CREATE TABLE processed_events (
    id            UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id      VARCHAR(100)  UNIQUE NOT NULL,
    event_type    VARCHAR(100)  NOT NULL,
    processed_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- Indexes
CREATE INDEX idx_inventory_product_id        ON inventory(product_id);
CREATE INDEX idx_reservations_order_id       ON inventory_reservations(order_id);
CREATE INDEX idx_outbox_created_at           ON outbox_events(created_at);
CREATE INDEX idx_outbox_aggregate            ON outbox_events(aggregate_type, aggregate_id);
CREATE INDEX idx_processed_events_event_id   ON processed_events(event_id);

-- =============================================================================
-- Seed data
--
-- PROD-A  Widget    — 100 units available  (normal happy-path item)
-- PROD-B  Gadget    —  50 units available  (normal happy-path item)
-- PROD-FAIL FailItem—   0 units available  (used in tests to trigger InsufficientStock)
-- =============================================================================
INSERT INTO inventory (product_id, product_name, available_quantity, reserved_quantity)
VALUES
    ('PROD-A',    'Widget',   100, 0),
    ('PROD-B',    'Gadget',    50, 0),
    ('PROD-FAIL', 'FailItem',   0, 0);
