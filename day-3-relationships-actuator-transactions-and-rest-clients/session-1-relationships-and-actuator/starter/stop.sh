#!/usr/bin/env sh
# Stops what run.sh started. ./stop.sh stops the applications; ./stop.sh --all stops MySQL too (data is kept).
set -eu
cd "$(dirname "$0")"

if [ -d .run ]; then
  for pidfile in .run/*.pid; do
    [ -f "$pidfile" ] || continue
    name="$(basename "$pidfile" .pid)"
    pid="$(cat "$pidfile")"
    if kill -0 "$pid" 2>/dev/null; then
      echo "Stopping ${name} (pid ${pid}) ..."
      kill "$pid"
    fi
    rm -f "$pidfile"
  done
fi

if [ "${1:-}" = "--all" ]; then
  docker compose stop
fi
