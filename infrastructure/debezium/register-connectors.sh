#!/usr/bin/env bash
# =============================================================================
# register-connectors.sh
# Registers all three Debezium connectors via the Connect REST API.
# Run AFTER infrastructure is healthy and AFTER Spring Boot has run Flyway
# migrations (so outbox_events tables exist in each DB).
#
# USAGE (from event-driven-commerce/ directory):
#   chmod +x infrastructure/debezium/register-connectors.sh
#   ./infrastructure/debezium/register-connectors.sh
# =============================================================================
set -euo pipefail

DEBEZIUM_URL="http://localhost:8085"
CONNECTORS_DIR="$(dirname "$0")/connectors"

echo ""
echo "═══════════════════════════════════════════════════════════"
echo "  Debezium Connector Registration"
echo "  Connect API: $DEBEZIUM_URL"
echo "═══════════════════════════════════════════════════════════"
echo ""

# ── Wait for Debezium Connect to be ready ─────────────────────────────────────
echo "▶ Waiting for Debezium Connect..."
for i in $(seq 1 20); do
    HTTP=$(curl -s -o /dev/null -w "%{http_code}" "$DEBEZIUM_URL/connectors" 2>/dev/null || echo "000")
    if [ "$HTTP" = "200" ]; then
        echo "  ✓ Debezium Connect is ready"
        break
    fi
    if [ $i -eq 20 ]; then
        echo "  ✗ Debezium not reachable at $DEBEZIUM_URL"
        echo "    Run: docker compose -f docker-compose.infra.yml up -d"
        exit 1
    fi
    echo "  ... waiting ($i/20)"
    sleep 3
done

echo ""

# ── Grant debezium user access in each DB ─────────────────────────────────────
# These grants need to run inside each database.
# We do this via docker exec to avoid requiring psql on the host.
echo "▶ Granting debezium user access in each database..."

for DB in orders_db inventory_db payment_db; do
    docker exec commerce-postgres psql -U commerce -d "$DB" -c "
        DO \$\$
        BEGIN
            IF NOT EXISTS (
                SELECT 1 FROM information_schema.role_table_grants
                WHERE grantee = 'debezium' AND table_name = 'outbox_events'
            ) THEN
                GRANT USAGE ON SCHEMA public TO debezium;
                GRANT SELECT ON ALL TABLES IN SCHEMA public TO debezium;
                ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO debezium;
            END IF;
        END
        \$\$;
    " > /dev/null 2>&1 && echo "  ✓ Grants applied in $DB" || echo "  ⚠ Could not apply grants in $DB (tables may not exist yet)"
done

# ── Create publications for logical replication ───────────────────────────────
echo ""
echo "▶ Creating PostgreSQL publications for outbox tables..."

for DB in orders_db inventory_db payment_db; do
    PUB_NAME="${DB%%_*}_outbox_pub"   # orders_outbox_pub, inventory_outbox_pub, payment_outbox_pub
    docker exec commerce-postgres psql -U commerce -d "$DB" -c "
        SELECT COUNT(*) FROM pg_publication WHERE pubname = '$PUB_NAME';
    " | grep -q "^ *0$" && \
    docker exec commerce-postgres psql -U commerce -d "$DB" -c "
        CREATE PUBLICATION $PUB_NAME FOR TABLE outbox_events;
    " > /dev/null 2>&1 && echo "  ✓ Publication $PUB_NAME created in $DB" || \
    echo "  ✓ Publication $PUB_NAME already exists in $DB"
done

# ── Register or update connectors ────────────────────────────────────────────
echo ""
echo "▶ Registering Debezium connectors..."

register_connector() {
    local FILE=$1
    local NAME
    NAME=$(python3 -c "import json,sys; print(json.load(sys.stdin)['name'])" < "$FILE")

    EXISTING=$(curl -s -o /dev/null -w "%{http_code}" "$DEBEZIUM_URL/connectors/$NAME" 2>/dev/null)

    if [ "$EXISTING" = "200" ]; then
        # Update existing connector config
        CONFIG=$(python3 -c "import json,sys; print(json.dumps(json.load(sys.stdin)['config']))" < "$FILE")
        curl -fsS -X PUT "$DEBEZIUM_URL/connectors/$NAME/config" \
            -H "Content-Type: application/json" \
            -d "$CONFIG" > /dev/null
        echo "  ✓ Updated connector: $NAME"
    else
        # Create new connector
        curl -fsS -X POST "$DEBEZIUM_URL/connectors" \
            -H "Content-Type: application/json" \
            -d @"$FILE" > /dev/null
        echo "  ✓ Registered connector: $NAME"
    fi
}

register_connector "$CONNECTORS_DIR/orders-connector.json"
register_connector "$CONNECTORS_DIR/inventory-connector.json"
register_connector "$CONNECTORS_DIR/payment-connector.json"

# ── Verify connector status ───────────────────────────────────────────────────
echo ""
echo "▶ Verifying connector status (may take ~10s to start)..."
sleep 5

for NAME in orders-outbox-connector inventory-outbox-connector payment-outbox-connector; do
    STATUS=$(curl -s "$DEBEZIUM_URL/connectors/$NAME/status" | python3 -c "
import json,sys
d = json.load(sys.stdin)
state = d.get('connector',{}).get('state','UNKNOWN')
print(state)
" 2>/dev/null || echo "UNKNOWN")
    if [ "$STATUS" = "RUNNING" ]; then
        echo "  ✓ $NAME: RUNNING"
    else
        echo "  ⚠ $NAME: $STATUS (check: curl $DEBEZIUM_URL/connectors/$NAME/status)"
    fi
done

echo ""
echo "═══════════════════════════════════════════════════════════"
echo "  ✓ Connector registration complete"
echo ""
echo "  Monitor connectors:"
echo "    curl http://localhost:8085/connectors | python3 -m json.tool"
echo "    curl http://localhost:8085/connectors/orders-outbox-connector/status | python3 -m json.tool"
echo ""
echo "  Kafka UI: http://localhost:8090"
echo "═══════════════════════════════════════════════════════════"
