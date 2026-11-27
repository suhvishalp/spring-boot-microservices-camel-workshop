#!/usr/bin/env sh
# Starts ShopCentral: the infrastructure with Docker Compose, then the application.
#
#   ./run.sh            start (builds the JAR first when it is missing)
#   ./run.sh --build    build again, then start
#   ./stop.sh           stop the application; the database keeps running (./stop.sh --all stops it too)
#
# Every port can be set from outside, here and in stop.sh:
#   MYSQL_PORT=13306 SERVER_PORT=18080 ./run.sh
# Logs are in logs/, process ids in .run/. Windows: run.cmd and stop.cmd do the same.
set -eu
cd "$(dirname "$0")"

MYSQL_PORT="${MYSQL_PORT:-3306}"
SERVER_PORT="${SERVER_PORT:-8080}"
export MYSQL_PORT SERVER_PORT

# name:jar:port, one line per application
SERVICES="shopcentral:shopcentral-app/target/shopcentral.jar:${SERVER_PORT}"

if [ "${1:-}" = "--build" ] || [ ! -f shopcentral-app/target/shopcentral.jar ]; then
  echo "Building (tests skipped; ./mvnw verify runs them) ..."
  ./mvnw -q -DskipTests package
fi

echo "Starting MySQL on port ${MYSQL_PORT} ..."
docker compose up -d --wait

mkdir -p logs .run
for service in $SERVICES; do
  name="${service%%:*}"; rest="${service#*:}"; jar="${rest%%:*}"; port="${rest#*:}"
  if [ -f ".run/${name}.pid" ] && kill -0 "$(cat ".run/${name}.pid")" 2>/dev/null; then
    echo "${name} is already running (pid $(cat ".run/${name}.pid"))"
    continue
  fi
  echo "Starting ${name} on port ${port} ..."
  nohup java -jar "${jar}" --server.port="${port}" ${RUN_ARGS:-} > "logs/${name}.log" 2>&1 &
  echo $! > ".run/${name}.pid"
done

# Wait until every application answers its health endpoint.
for service in $SERVICES; do
  name="${service%%:*}"; port="${service##*:}"
  tries=0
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
done
