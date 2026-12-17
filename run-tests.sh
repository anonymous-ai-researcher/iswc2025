#!/bin/sh
# Runs the tests: the examples of the paper, and the semantic checks on finite interpretations.
set -e
cd "$(dirname "$0")"
[ -d build/test ] || ./build.sh
java -Dfile.encoding=UTF-8 -cp build/main:build/test proto.PaperExamples
java -Dfile.encoding=UTF-8 -cp build/main:build/test proto.SemanticChecks 2026 3000
java -Dfile.encoding=UTF-8 -cp build/main:build/test proto.SimplifyChecks 2026 3000
