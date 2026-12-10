#!/bin/sh
# Builds (if needed) and starts FloodSense Desktop. Extra arguments go to the app, e.g. ./run.sh --page Navigator
set -e
cd "$(dirname "$0")"
if [ ! -f dist/FloodSense.jar ] || [ -n "$(find src -newer dist/FloodSense.jar -type f | head -1)" ]; then ./build.sh; fi
exec java -Xdock:name=FloodSense -jar dist/FloodSense.jar "$@"
