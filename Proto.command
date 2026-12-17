#!/bin/sh
# macOS: double-click to open the window of Proto.
cd "$(dirname "$0")"
if ! command -v java > /dev/null 2>&1; then
  echo "Java was not found. Install a Java runtime, version 8 or later, for instance from https://adoptium.net"
  echo "and start this file again."
  exit 1
fi
exec java -jar proto.jar
