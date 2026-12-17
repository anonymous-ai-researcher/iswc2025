#!/bin/sh
# Linux: builds a self-contained application in packaging/out/Proto that needs no installed Java.
# Needs a JDK 17 or later (for jpackage). Start it with packaging/out/Proto/bin/Proto.
set -e
cd "$(dirname "$0")/.."
[ -f proto.jar ] || ./build.sh
rm -rf packaging/in packaging/out && mkdir -p packaging/in && cp proto.jar packaging/in/
jpackage --type app-image --name Proto --app-version 2.0 --input packaging/in --main-jar proto.jar \
  --main-class proto.Main --dest packaging/out
echo "created packaging/out/Proto (start: packaging/out/Proto/bin/Proto)"
