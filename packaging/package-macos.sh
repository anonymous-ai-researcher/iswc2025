#!/bin/sh
# macOS: builds Proto.app and a disk image Proto-2.0.dmg in packaging/out; they need no installed Java.
# Needs a JDK 17 or later (for jpackage). Run it on a Mac; an Intel Mac produces an Intel application,
# an Apple-silicon Mac an Apple-silicon one.
set -e
cd "$(dirname "$0")/.."
[ -f proto.jar ] || ./build.sh
rm -rf packaging/in packaging/out && mkdir -p packaging/in && cp proto.jar packaging/in/
jpackage --type dmg --name Proto --app-version 2.0 --input packaging/in --main-jar proto.jar \
  --main-class proto.Main --dest packaging/out
echo "created packaging/out/Proto-2.0.dmg"
