#!/bin/sh
# Reproduces Example 1 of the paper: forgets A1, ..., A99 and compares the result with the result
# stated in the paper, {A0 <= A100, A0 <= some r.A100}. Needs only Java 8 or later.
cd "$(dirname "$0")"
if ! command -v java > /dev/null 2>&1; then echo "Java was not found (version 8 or later is needed)."; exit 1; fi
out="${TMPDIR:-/tmp}/proto-example-1-$$.txt"
echo "Input:  examples/example-1.dl (101 axioms)   Forget: A1, ..., A99 (examples/example-1.forget.txt)"
java -Dfile.encoding=UTF-8 -jar proto.jar examples/example-1.dl examples/example-1.forget.txt "$out" > /dev/null || exit 1
echo "Result:"; sed 's/^/  /' "$out"
if [ "$(sort "$out")" = "$(sort examples/example-1.expected.txt)" ]; then
  echo "MATCH: this is the result stated in Example 1 of the paper."; rm -f "$out"; exit 0
else
  echo "MISMATCH with examples/example-1.expected.txt"; exit 1
fi
