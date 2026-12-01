-- Run in each service database to grant debezium read access
-- Execute once per DB after init.sql

-- In orders_db:
GRANT USAGE ON SCHEMA public TO debezium;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO debezium;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO debezium;

-- Create publication for logical replication (pgoutput plugin)
-- Debezium connector will create replication slots automatically
CREATE PUBLICATION debezium_pub FOR TABLE outbox_events;
