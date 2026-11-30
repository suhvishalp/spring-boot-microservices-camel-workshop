#!/usr/bin/env sh
# D8-S2 Lab 4: the stand-alone Camel application. One route on Camel Main, no Spring Boot: it watches
# feeds/agent/outbox and posts each JSON feed file to the catalogue's API, POST /api/supplier-feeds/{supplier}.
#
#   ./feed-agent.sh                 start it here, in the foreground; Ctrl+C stops it
#   cp feeds/northfield.json feeds/agent/outbox/      (in a second terminal) and watch the first
#
# Needs catalog-service to be running (./run.sh, or the light start of D7-S1) and the JAR to be built
# (./run.sh --build, or ./mvnw -q -DskipTests package). The same CATALOG_PORT as there, if you moved it.
# JVM_ARGS as for the services; this program is content with -Xmx64m. Windows: feed-agent.cmd.
set -eu
cd "$(dirname "$0")"

CATALOG_PORT="${CATALOG_PORT:-8081}"
JVM_ARGS="${JVM_ARGS:--Xmx64m}"
export CATALOG_PORT

if [ ! -f feed-agent/target/feed-agent.jar ]; then
  echo "Building feed-agent ..."
  ./mvnw -q -DskipTests package -pl feed-agent
fi

mkdir -p feeds/agent/outbox
echo "feed-agent: watching feeds/agent/outbox, delivering to http://localhost:${CATALOG_PORT}. Ctrl+C stops it."
# The libraries are beside the JAR, in feed-agent/target/lib; the JAR's manifest names them.
exec java ${JVM_ARGS} -jar feed-agent/target/feed-agent.jar
