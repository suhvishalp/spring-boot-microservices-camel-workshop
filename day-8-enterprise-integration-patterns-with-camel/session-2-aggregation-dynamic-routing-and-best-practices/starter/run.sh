#!/usr/bin/env sh
# Starts ShopCentral: the infrastructure with Docker Compose (MySQL, Redis, and from D7-S2 ActiveMQ and Kafka),
# the config server, the registry, the five services, and the gateway: eight JVMs. The order matters: a service asks the config server for its configuration before anything
# else, and registers with the registry when it starts.
#
#   ./run.sh            start (builds the JARs first when they are missing)
#   ./run.sh --build    build again, then start
#   ./stop.sh           stop the services; the database keeps running (./stop.sh --all stops it too)
#
# Every port can be set from outside:
#   MYSQL_PORT=13306 CONFIG_PORT=18888 DISCOVERY_PORT=18761 CATALOG_PORT=18081 PRICING_PORT=18082 \
#     ORDER_PORT=18083 INVENTORY_PORT=18084 NOTIFICATION_PORT=18087 GATEWAY_PORT=18080 REDIS_PORT=16379 \
#     ACTIVEMQ_PORT=16161 ACTIVEMQ_CONSOLE_PORT=18161 KAFKA_PORT=19192 ./run.sh
#
# A light start, for a laptop with 8 GB or a session that needs only part of the system: START names the
# processes to start (the config server is always needed; the registry by everything that calls by name).
#   START="config-server discovery-server pricing-service" ./run.sh                     D5-S2
#   START="config-server discovery-server catalog-service pricing-service api-gateway" ./run.sh     D6-S1, reads
#   INFRA="mysql" START="config-server discovery-server catalog-service" ./run.sh       D7-S1, D8-S1: the supplier feed
#   INFRA="mysql activemq" START="config-server discovery-server catalog-service inventory-service pricing-service notification-service order-service" ./run.sh
#                                                                                       D7-S2, D8-S2: order events and the
#                                                                                       checkout preview (no gateway, no Kafka)
# INFRA names the containers to start (default: mysql redis activemq kafka). Kafka is only needed while the
# order events travel over it:
#   ORDER_EVENTS=kafka ./run.sh      order-service sends to the Kafka topic and notification-service reads it
#                                    (default: activemq). Stop the two services first if they are running.
#
# The stand-alone Camel application of D8-S2 is not started here: ./feed-agent.sh, in a terminal of its own.
#
# Eight JVMs on one laptop: each gets a small heap, JVM_ARGS (default -Xmx256m). JVM_ARGS=-Xmx192m ./run.sh for
# less. Logs are in logs/, process ids in .run/.
# Windows: run.cmd and stop.cmd do the same.
set -eu
cd "$(dirname "$0")"

MYSQL_PORT="${MYSQL_PORT:-3306}"
CONFIG_PORT="${CONFIG_PORT:-8888}"
DISCOVERY_PORT="${DISCOVERY_PORT:-8761}"
CATALOG_PORT="${CATALOG_PORT:-8081}"
PRICING_PORT="${PRICING_PORT:-8082}"
ORDER_PORT="${ORDER_PORT:-8083}"
INVENTORY_PORT="${INVENTORY_PORT:-8084}"
NOTIFICATION_PORT="${NOTIFICATION_PORT:-8087}"
REDIS_PORT="${REDIS_PORT:-6379}"
GATEWAY_PORT="${GATEWAY_PORT:-8080}"
ACTIVEMQ_PORT="${ACTIVEMQ_PORT:-61616}"
ACTIVEMQ_CONSOLE_PORT="${ACTIVEMQ_CONSOLE_PORT:-8161}"
KAFKA_PORT="${KAFKA_PORT:-9092}"
# The containers to start, and how the order events travel (activemq or kafka).
INFRA="${INFRA:-mysql redis activemq kafka}"
ORDER_EVENTS="${ORDER_EVENTS:-}"
# The second catalogue instance of second-catalog.sh: the gateway's canary route sends to it.
CATALOG2_PORT="${CATALOG2_PORT:-8091}"
JVM_ARGS="${JVM_ARGS:--Xmx256m}"
# Where the config server finds the configuration: the local Git repository that config-repo.sh makes. Set
# CONFIG_GIT_URI to a remote repository (https://...) to use that one instead.
CONFIG_GIT_URI="${CONFIG_GIT_URI:-file://$(pwd)/local-config-repo}"
# The key the config server decrypts {cipher} values with. This default is the CLASSROOM's key: it is written
# here, so it protects nothing. A real key exists only in the environment of the config server.
ENCRYPT_KEY="${ENCRYPT_KEY:-shopcentral-classroom-key-not-a-secret}"
# Exported: every service reads its own port, and the config server's and the registry's, from these variables.
export MYSQL_PORT CONFIG_PORT DISCOVERY_PORT CATALOG_PORT PRICING_PORT ORDER_PORT INVENTORY_PORT NOTIFICATION_PORT
export GATEWAY_PORT CATALOG2_PORT REDIS_PORT ACTIVEMQ_PORT ACTIVEMQ_CONSOLE_PORT KAFKA_PORT
export CONFIG_GIT_URI ENCRYPT_KEY

# name:port, one per process, in starting order. The JAR is <name>/target/<name>.jar.
ALL="config-server:${CONFIG_PORT} discovery-server:${DISCOVERY_PORT} catalog-service:${CATALOG_PORT} pricing-service:${PRICING_PORT} inventory-service:${INVENTORY_PORT} notification-service:${NOTIFICATION_PORT} order-service:${ORDER_PORT} api-gateway:${GATEWAY_PORT}"
START="${START:-}"

if [ "${1:-}" = "--build" ] || [ ! -f order-service/target/order-service.jar ]; then
  echo "Building (tests skipped; ./mvnw verify runs them) ..."
  ./mvnw -q -DskipTests package
fi

echo "Starting the containers: ${INFRA} (MySQL ${MYSQL_PORT}, Redis ${REDIS_PORT}, ActiveMQ ${ACTIVEMQ_PORT} with its console on ${ACTIVEMQ_CONSOLE_PORT}, Kafka ${KAFKA_PORT}) ..."
# shellcheck disable=SC2086
docker compose up -d --wait ${INFRA}

# How the order events travel is a setting of order-service and notification-service; given on the command
# line it is above what the config server says.
EVENTS_ARG=""
if [ -n "$ORDER_EVENTS" ]; then
  EVENTS_ARG="--shopcentral.order-events.transport=${ORDER_EVENTS}"
  echo "Order events travel over ${ORDER_EVENTS}"
fi

case "$CONFIG_GIT_URI" in
  file:*) ./config-repo.sh ;;
esac

mkdir -p logs .run

# Whether a process is to be started: all of them, unless START names some.
wanted() {
  [ -z "$START" ] && return 0
  case " $START " in *" $1 "*) return 0 ;; esac
  return 1
}

# Waits until a process answers its health endpoint; gives up after 90 seconds or when the process has died.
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

for process in $ALL; do
  name="${process%%:*}"; port="${process##*:}"; jar="${name}/target/${name}.jar"
  wanted "$name" || continue
  if [ -f ".run/${name}.pid" ] && kill -0 "$(cat ".run/${name}.pid")" 2>/dev/null; then
    echo "${name} is already running (pid $(cat ".run/${name}.pid"))"
    continue
  fi
  echo "Starting ${name} on port ${port} ..."
  nohup java ${JVM_ARGS} -jar "${jar}" --server.port="${port}" ${EVENTS_ARG} ${RUN_ARGS:-} > "logs/${name}.log" 2>&1 &
  echo $! > ".run/${name}.pid"
  # The config server and the registry one after the other, and nothing else until each answers: the
  # services ask the first for their configuration and register with the second.
  if [ "$name" = "config-server" ] || [ "$name" = "discovery-server" ]; then
    wait_for "$name" "$port"
  fi
done

for process in $ALL; do
  name="${process%%:*}"; port="${process##*:}"
  wanted "$name" || continue
  [ "$name" = "config-server" ] || [ "$name" = "discovery-server" ] || wait_for "$name" "$port"
done

echo "The shop: http://localhost:${GATEWAY_PORT}/api/products  (the gateway; give it ten seconds to learn where the services are)"
echo "The registry: http://localhost:${DISCOVERY_PORT}/"
echo "The configuration: http://localhost:${CONFIG_PORT}/order-service/default  from ${CONFIG_GIT_URI}"
echo "The ActiveMQ console: http://localhost:${ACTIVEMQ_CONSOLE_PORT}/  (admin / admin)"
