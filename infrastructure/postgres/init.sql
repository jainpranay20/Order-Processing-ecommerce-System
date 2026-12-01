-- =============================================================================
-- PostgreSQL initialization script
-- Creates separate databases for each microservice + a dedicated debezium user
--
-- WHY SEPARATE DATABASES?
--   Each service owns its data. No other service can query or join across them.
--   This enforces the microservice boundary at the database level.
--   In production these would be entirely separate PostgreSQL instances.
-- =============================================================================

-- Debezium replication user
-- Needs REPLICATION privilege to create replication slots and read WAL
CREATE USER debezium WITH REPLICATION LOGIN PASSWORD 'debezium';

-- Service databases
CREATE DATABASE orders_db     OWNER commerce;
CREATE DATABASE inventory_db  OWNER commerce;
CREATE DATABASE payment_db    OWNER commerce;
CREATE DATABASE notification_db OWNER commerce;

-- Grant connect to debezium user (it needs to connect to each DB to create slots)
GRANT CONNECT ON DATABASE orders_db      TO debezium;
GRANT CONNECT ON DATABASE inventory_db   TO debezium;
GRANT CONNECT ON DATABASE payment_db     TO debezium;
