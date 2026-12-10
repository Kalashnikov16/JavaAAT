#!/bin/sh
# Builds FloodSense Desktop with only the JDK (21+): no Maven, Gradle or downloads.
set -e
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/classes dist
javac --release 21 -encoding UTF-8 -Xlint:-options -d build/classes $(find src/main/java -name '*.java')
cp -R src/main/resources/. build/classes/
printf 'Main-Class: com.floodsense.App\n' > build/manifest.txt
jar --create --file dist/FloodSense.jar --manifest build/manifest.txt -C build/classes .
echo "Built dist/FloodSense.jar"
