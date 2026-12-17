#!/bin/sh
# Linux: opens the window of Proto; with arguments, runs the command line (see the README).
cd_dir="$(cd "$(dirname "$0")" && pwd)"
if ! command -v java > /dev/null 2>&1; then
  echo "Java was not found. Install a Java runtime, version 8 or later (for instance: sudo apt install default-jre)."
  exit 1
fi
exec java -jar "$cd_dir/proto.jar" "$@"
