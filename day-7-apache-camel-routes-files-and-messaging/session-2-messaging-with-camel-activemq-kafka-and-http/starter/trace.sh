#!/usr/bin/env sh
# D6-S2 Lab 4: one request followed from the gateway to the database, by its request id. From D7-S2 the id
# crosses the message broker too: it travels in a header of the order event.
#
#   ./trace.sh                 places an order through the gateway under a new id, then follows it
#   ./trace.sh checkout-42     follows a request that was already made under that id (nothing is sent)
#
# What it shows: every log line with the id, service by service in the order the request travelled, and the
# rows the request left in three databases. Run ./run.sh first; the same GATEWAY_PORT as there, if you moved
# it. Windows: trace.cmd.
set -eu
cd "$(dirname "$0")"

GATEWAY_PORT="${GATEWAY_PORT:-8080}"

if [ -n "${1:-}" ]; then
  ID="$1"
else
  ID="trace-$(date +%H%M%S)"
  echo "=== POST http://localhost:${GATEWAY_PORT}/api/orders   X-Request-Id: ${ID}"
  curl -s -i -X POST "http://localhost:${GATEWAY_PORT}/api/orders" \
    -H "Content-Type: application/json" -H "X-Request-Id: ${ID}" \
    -d '{"storeKey": "in", "email": "asha@example.com", "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}' \
    | grep -i -E "^HTTP|^x-request-id|^x-served-by|^location|orderNumber" | cut -c1-200
  echo
  # The last log lines of a request are written just after its answer is sent, and from D7-S2 the
  # confirmation is made after it: the order event crosses a queue (or a topic) to notification-service.
  sleep 3
fi

# The order the request travels in. catalog-service-2 only has lines when second-catalog.sh is running.
for service in api-gateway order-service catalog-service catalog-service-2 inventory-service pricing-service notification-service; do
  [ -f "logs/${service}.log" ] || continue
  lines="$(grep -F "[${ID}]" "logs/${service}.log" || true)"
  [ -n "$lines" ] || continue
  echo "=== ${service}: $(printf '%s\n' "$lines" | wc -l | tr -d ' ') line(s)"
  # Without the date, the process id and the thread: time, level, logger, message. (Everything up to the id
  # goes; a Camel consumer's thread name has brackets of its own.)
  printf '%s\n' "$lines" | sed -E "s/^[0-9-]+T([0-9:.]+)[^ ]* +([A-Z]+) .*\[${ID}\] /\1 \2 /" | cut -c1-230
done

sql() {
  docker compose exec -T mysql mysql -ushopcentral -pshopcentral --table -e "$1" 2>/dev/null
}

echo
echo "=== orders.order_attempts: the audit trail remembers the request id"
sql "SELECT id, email, outcome, detail, request_id FROM orders.order_attempts WHERE request_id = '${ID}'"
ORDER="$(sql "SELECT detail FROM orders.order_attempts WHERE request_id = '${ID}' AND outcome = 'PLACED'" | grep -o 'SC-[0-9]*' | head -n 1 || true)"
if [ -n "$ORDER" ]; then
  echo "=== orders.orders and orders.order_lines: order ${ORDER}"
  sql "SELECT order_number, email, total, status, reservation_id FROM orders.orders WHERE order_number = '${ORDER}'"
  sql "SELECT l.sku, l.quantity, l.line_total FROM orders.order_lines l JOIN orders.orders o ON o.id = l.order_id WHERE o.order_number = '${ORDER}'"
  echo "=== inventory.reservations: found by the reservation id the order remembers (no foreign key: another database)"
  sql "SELECT r.id, r.reference, r.status FROM inventory.reservations r WHERE r.id = (SELECT reservation_id FROM orders.orders WHERE order_number = '${ORDER}')"
  echo "=== notification.order_confirmations: the same request id, on the other side of the queue (it travelled in the message header requestId)"
  sql "SELECT order_number, email, total, store_name, sent_at, request_id FROM notification.order_confirmations WHERE request_id = '${ID}'"
else
  echo "(no order was placed under ${ID}: no rows in orders.orders, inventory or notification to show)"
fi
