#!/usr/bin/env sh
# Starts ShopCentral: the infrastructure with Docker Compose, the registry, then every service.
#
#   ./run.sh            start (builds the JARs first when they are missing)
#   ./run.sh --build    build again, then start
#   ./stop.sh           stop the services; the database keeps running (./stop.sh --all stops it too)
#
# Every port can be set from outside:
#   MYSQL_PORT=13306 DISCOVERY_PORT=18761 CATALOG_PORT=18081 PRICING_PORT=18082 ORDER_PORT=18083 \
#     INVENTORY_PORT=18084 ./run.sh
# Six JVMs on one laptop: each gets a small heap, JVM_ARGS (default -Xmx256m). JVM_ARGS=-Xmx192m ./run.sh for less.
# Logs are in logs/, process ids in .run/. Windows: run.cmd and stop.cmd do the same.
set -eu
cd "$(dirname "$0")"

MYSQL_PORT="${MYSQL_PORT:-3306}"
DISCOVERY_PORT="${DISCOVERY_PORT:-8761}"
CATALOG_PORT="${CATALOG_PORT:-8081}"
PRICING_PORT="${PRICING_PORT:-8082}"
ORDER_PORT="${ORDER_PORT:-8083}"
INVENTORY_PORT="${INVENTORY_PORT:-8084}"
JVM_ARGS="${JVM_ARGS:--Xmx256m}"
# Exported: every service reads its own port, and the registry's, from these variables.
export MYSQL_PORT DISCOVERY_PORT CATALOG_PORT PRICING_PORT ORDER_PORT INVENTORY_PORT

# name:port, one per service, in starting order: the registry first. The JAR is <name>/target/<name>.jar.
SERVICES="discovery-server:${DISCOVERY_PORT} catalog-service:${CATALOG_PORT} pricing-service:${PRICING_PORT} inventory-service:${INVENTORY_PORT} order-service:${ORDER_PORT}"

if [ "${1:-}" = "--build" ] || [ ! -f order-service/target/order-service.jar ]; then
  echo "Building (tests skipped; ./mvnw verify runs them) ..."
  ./mvnw -q -DskipTests package
fi

echo "Starting MySQL on port ${MYSQL_PORT} ..."
docker compose up -d --wait

mkdir -p logs .run

# Waits until a service answers its health endpoint; gives up after 90 seconds or when the process has died.
wait_for() {
  name="$1"; port="$2"; tries=0
  until curl -fs "http://localhost:${port}/actuator/health" > /dev/null 2>&1; do
    tries=$((tries + 1))
    if [ "$tries" -gt 90 ] || ! kill -0 "$(cat ".run/${name}.pid")" 2>/dev/null; then
      echo "${name} did not start. Last lines of logs/${name}.log:"
      tail -n 20 "logs/${name}.log"
      exit 1
    fi
    sleep 1
  done
  echo "${name} is up: http://localhost:${port}/actuator/health"
}

for service in $SERVICES; do
  name="${service%%:*}"; port="${service##*:}"; jar="${name}/target/${name}.jar"
  if [ -f ".run/${name}.pid" ] && kill -0 "$(cat ".run/${name}.pid")" 2>/dev/null; then
    echo "${name} is already running (pid $(cat ".run/${name}.pid"))"
    continue
  fi
  echo "Starting ${name} on port ${port} ..."
  nohup java ${JVM_ARGS} -jar "${jar}" --server.port="${port}" ${RUN_ARGS:-} > "logs/${name}.log" 2>&1 &
  echo $! > ".run/${name}.pid"
  # The registry first, and nothing else until it answers: the others register when they start.
  if [ "$name" = "discovery-server" ]; then
    wait_for "$name" "$port"
  fi
done

for service in $SERVICES; do
  name="${service%%:*}"; port="${service##*:}"
  [ "$name" = "discovery-server" ] || wait_for "$name" "$port"
done

echo "The registry: http://localhost:${DISCOVERY_PORT}/  (give the services ten seconds to find each other)"
