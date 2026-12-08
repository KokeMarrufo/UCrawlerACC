#!/bin/sh
set -eu
cd "$(dirname "$0")"
if [ -x ./mvnw ]; then
    exec ./mvnw -q compile exec:java "-Dportal.port=${PORTAL_PORT:-8748}" "-Dfinder.maxPages=${FINDER_MAX_PAGES:-1}"
fi
exec mvn -q compile exec:java "-Dportal.port=${PORTAL_PORT:-8748}" "-Dfinder.maxPages=${FINDER_MAX_PAGES:-1}"
