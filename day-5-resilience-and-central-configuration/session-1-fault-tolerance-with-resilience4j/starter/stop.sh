#!/usr/bin/env sh
# Stops what run.sh (and second-catalog.sh) started. ./stop.sh stops the services and the registry;
# ./stop.sh --all stops MySQL too (data is kept).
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
  # The services first: each cancels its lease on the way out, which takes a few seconds. The registry last,
  # when they are gone (or after 20 seconds), so that it is there to hear them.
  for pidfile in .run/*.pid; do
    [ "$pidfile" = ".run/discovery-server.pid" ] || stop "$pidfile"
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
fi

if [ "${1:-}" = "--all" ]; then
  docker compose stop
fi
