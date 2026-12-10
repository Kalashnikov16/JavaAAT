#!/bin/sh
# Packages FloodSense Desktop as a double-clickable macOS app (dist/FloodSense.app) with its own Java runtime.
# Pass --dmg to also build a disk image. Needs JDK 21+ (jpackage ships with it); builds for this Mac's CPU (Apple Silicon here).
set -e
cd "$(dirname "$0")"
./build.sh
rm -rf build/FloodSense.iconset build/pkg dist/FloodSense.app
java -cp dist/FloodSense.jar com.floodsense.ui.AppIcon build/FloodSense.iconset
iconutil -c icns build/FloodSense.iconset -o build/FloodSense.icns
mkdir -p build/pkg && cp dist/FloodSense.jar build/pkg/
TYPE=app-image
[ "$1" = "--dmg" ] && TYPE=dmg
# jdk.crypto.ec is loaded indirectly (TLS elliptic-curve keys), so jdeps does not list it; without it HTTPS fails with handshake_failure.
jpackage --type "$TYPE" --name FloodSense --app-version 1.1 --vendor "FloodSense student prototype" \
  --input build/pkg --main-jar FloodSense.jar --main-class com.floodsense.App \
  --icon build/FloodSense.icns --dest dist \
  --add-modules java.desktop,java.net.http,java.prefs,jdk.httpserver,java.logging,jdk.crypto.ec \
  --java-options "-Xdock:name=FloodSense" --mac-package-identifier com.floodsense.desktop
echo "Packaged into dist/ ($TYPE)"
