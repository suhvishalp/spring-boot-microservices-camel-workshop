#!/usr/bin/env sh
# Stops what run.sh (and second-catalog.sh) started. ./stop.sh stops the gateway, the services, the registry and
# the config server; ./stop.sh --all stops the containers too: MySQL, Redis, ActiveMQ and Kafka (MySQL's data is kept). local-config-repo/ is left
# as it is.
set -eu
cd "$(dirname "$0")"

stopping=""

stop() {
  pidfile="$1"
  [ -f "$pidfile" ] || return 0
  name="$(basename "$pidfile" .pid)"
  pid="$(cat "$pidfile")"
  if kill -0 "$pid" 2>/dev/null; then
    echo "Stopping ${name} (pid ${pid}) ..."
    kill "$pid"
    stopping="${stopping} ${pid}"
  fi
  rm -f "$pidfile"
}

if [ -d .run ]; then
  # The gateway and the services first: each cancels its lease on the way out, which takes a few seconds. The
  # registry when they are gone (or after 20 seconds), so that it is there to hear them; the config server last.
  for pidfile in .run/*.pid; do
    [ "$pidfile" = ".run/discovery-server.pid" ] || [ "$pidfile" = ".run/config-server.pid" ] || stop "$pidfile"
  done
  if [ -f .run/discovery-server.pid ]; then
    tries=0
    while [ "$tries" -lt 20 ]; do
      alive=""
      for pid in $stopping; do
        if kill -0 "$pid" 2>/dev/null; then alive="yes"; fi
      done
      [ -n "$alive" ] || break
      tries=$((tries + 1))
      sleep 1
    done
    stop .run/discovery-server.pid
  fi
  stop .run/config-server.pid
fi

if [ "${1:-}" = "--all" ]; then
  docker compose stop
fi
