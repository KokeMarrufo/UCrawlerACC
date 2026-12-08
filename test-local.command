#!/bin/sh
set -eu
cd "$(dirname "$0")"
if [ -x ./mvnw ]; then
    exec ./mvnw test
fi
exec mvn test
