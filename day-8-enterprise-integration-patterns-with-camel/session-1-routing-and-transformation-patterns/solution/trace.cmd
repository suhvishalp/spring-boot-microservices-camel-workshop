@echo off
rem D6-S2 Lab 4: one request followed from the gateway to the database, by its request id.
rem
rem   trace.cmd                 places an order through the gateway under a new id, then follows it
rem   trace.cmd checkout-42     follows a request that was already made under that id (nothing is sent)
rem
rem What it shows: every log line with the id, service by service in the order the request travelled, and the
rem rows the request left in three databases. Run run.cmd first; the same GATEWAY_PORT as there, if you moved
rem it. In PowerShell type .\trace.cmd.
setlocal
cd /d "%~dp0"

if "%GATEWAY_PORT%"=="" set "GATEWAY_PORT=8080"

set "ID=%~1"
if not "%ID%"=="" goto follow
set "ID=trace-%RANDOM%"
echo === POST http://localhost:%GATEWAY_PORT%/api/orders   X-Request-Id: %ID%
curl -s -i -X POST "http://localhost:%GATEWAY_PORT%/api/orders" -H "Content-Type: application/json" -H "X-Request-Id: %ID%" -d "{\"storeKey\": \"in\", \"email\": \"asha@example.com\", \"lines\": [{\"sku\": \"KURTA-M\", \"quantity\": 3}, {\"sku\": \"SPEAKER-BLK\", \"quantity\": 1}]}"
echo.
rem The last log lines of a request are written just after its answer is sent, and from D7-S2 the
rem confirmation is made after it: the order event crosses a queue (or a topic) to notification-service.
ping -n 4 127.0.0.1 > nul

:follow
rem The order the request travels in. catalog-service-2 only has lines when second-catalog.cmd is running.
for %%S in (api-gateway order-service catalog-service catalog-service-2 inventory-service pricing-service notification-service) do (
  if exist logs\%%S.log (
    echo === %%S
    findstr /L /C:"[%ID%]" logs\%%S.log
  )
)

echo.
echo === orders.order_attempts: the audit trail remembers the request id
docker compose exec -T mysql mysql -ushopcentral -pshopcentral --table -e "SELECT id, email, outcome, detail, request_id FROM orders.order_attempts WHERE request_id = '%ID%'" 2> nul
echo === orders.orders: the order whose number is in that entry
docker compose exec -T mysql mysql -ushopcentral -pshopcentral --table -e "SELECT o.order_number, o.email, o.total, o.status, o.reservation_id FROM orders.orders o JOIN orders.order_attempts a ON a.detail = o.order_number WHERE a.request_id = '%ID%' AND a.outcome = 'PLACED'" 2> nul
echo === orders.order_lines: the lines of that order
docker compose exec -T mysql mysql -ushopcentral -pshopcentral --table -e "SELECT l.sku, l.quantity, l.line_total FROM orders.order_lines l JOIN orders.orders o ON o.id = l.order_id JOIN orders.order_attempts a ON a.detail = o.order_number WHERE a.request_id = '%ID%' AND a.outcome = 'PLACED'" 2> nul
echo === inventory.reservations: found by the reservation id the order remembers
docker compose exec -T mysql mysql -ushopcentral -pshopcentral --table -e "SELECT r.id, r.reference, r.status FROM inventory.reservations r WHERE r.id IN (SELECT o.reservation_id FROM orders.orders o JOIN orders.order_attempts a ON a.detail = o.order_number WHERE a.request_id = '%ID%' AND a.outcome = 'PLACED')" 2> nul
echo === notification.order_confirmations: the same request id, on the other side of the queue (it travelled in the message header requestId)
docker compose exec -T mysql mysql -ushopcentral -pshopcentral --table -e "SELECT order_number, email, total, store_name, sent_at, request_id FROM notification.order_confirmations WHERE request_id = '%ID%'" 2> nul
exit /b 0
