#!/usr/bin/env sh
# A second instance of catalog-service, for the load-balancing and dead-instance labs (D4-S2).
#
#   ./second-catalog.sh           start it on CATALOG2_PORT (8091); it registers as catalog-service:8091
#   ./second-catalog.sh --kill    kill it WITHOUT a goodbye (kill -9): no deregistration, as in a crash
#   ./stop.sh                     stops it properly, with everything else: it cancels its lease on the way out
#
# Run ./run.sh first. The same MYSQL_PORT, CONFIG_PORT and DISCOVERY_PORT as there, if you moved them: this instance reads
# them from the environment of the terminal it is started in, not from run.sh.
set -eu
cd "$(dirname "$0")"

CATALOG2_PORT="${CATALOG2_PORT:-8091}"
JVM_ARGS="${JVM_ARGS:--Xmx256m}"
name="catalog-service-2"

if [ "${1:-}" = "--kill" ]; then
  if [ -f ".run/${name}.pid" ] && kill -0 "$(cat ".run/${name}.pid")" 2>/dev/null; then
    kill -9 "$(cat ".run/${name}.pid")"
    echo "${name} is dead (pid $(cat ".run/${name}.pid"), killed at $(date +%H:%M:%S)). The registry does not know yet."
  else
    echo "${name} is not running"
  fi
  rm -f ".run/${name}.pid"
  exit 0
fi

mkdir -p logs .run
echo "Starting ${name} on port ${CATALOG2_PORT} ..."
nohup java ${JVM_ARGS} -jar catalog-service/target/catalog-service.jar --server.port="${CATALOG2_PORT}" ${RUN_ARGS:-} \
  > "logs/${name}.log" 2>&1 &
echo $! > ".run/${name}.pid"

tries=0
until curl -fs "http://localhost:${CATALOG2_PORT}/actuator/health" > /dev/null 2>&1; do
  tries=$((tries + 1))
  if [ "$tries" -gt 90 ] || ! kill -0 "$(cat ".run/${name}.pid")" 2>/dev/null; then
    echo "${name} did not start. Last lines of logs/${name}.log:"
    tail -n 20 "logs/${name}.log"
    exit 1
  fi
  sleep 1
done
echo "${name} is up: http://localhost:${CATALOG2_PORT}/actuator/health"
