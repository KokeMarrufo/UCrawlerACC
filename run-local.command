#!/bin/bash
set -e
cd "$(dirname "$0")"
tools_dir="$(pwd)/../gradfinder-local-tools"
if [ -d "$tools_dir/jdk-25.0.5.1+2/Contents/Home" ]; then
    export JAVA_HOME="$tools_dir/jdk-25.0.5.1+2/Contents/Home"
fi
maven_bin="$tools_dir/maven/wrapper/dists/apache-maven-3.10.1/987df3ef/bin/mvn"
if [ -x "$maven_bin" ]; then
    exec "$maven_bin" -o "-Dmaven.repo.local=$tools_dir/m2" -q compile exec:java "-Dportal.port=${PORTAL_PORT:-8748}" "-Dfinder.maxPages=${FINDER_MAX_PAGES:-1}"
fi
exec mvn -q compile exec:java "-Dportal.port=${PORTAL_PORT:-8748}" "-Dfinder.maxPages=${FINDER_MAX_PAGES:-1}"
