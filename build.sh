#!/bin/sh
# Builds proto.jar. Needs only a JDK (version 9 or later); no library is used.
# The jar runs on Java 8 and later.
set -e
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/main build/test
javac -encoding UTF-8 --release 8 -Xlint:-options -d build/main $(find src/main/java -name '*.java')
javac -encoding UTF-8 --release 8 -Xlint:-options -cp build/main -d build/test $(find src/test/java -name '*.java')
cp -r src/main/resources/. build/main/
printf 'Main-Class: proto.Main\n' > build/manifest.txt
jar cfm proto.jar build/manifest.txt -C build/main .
echo "built proto.jar"
