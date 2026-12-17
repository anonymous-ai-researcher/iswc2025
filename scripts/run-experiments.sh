#!/bin/sh
# Runs the four configurations on every ontology that meets the selection of the paper.
# usage: scripts/run-experiments.sh CORPUS_DIR OUT_DIR [TASKS] [TIMEOUT_S] [HEAP]
# The four configurations run at the same time, one Java process each (each needs HEAP of memory).
# Set SEQUENTIAL=1 to run them one after the other. Every run can be interrupted and restarted with
# the same arguments; finished tasks are skipped.
set -e
CORPUS="$1"; OUT="$2"; TASKS="${3:-100}"; TIMEOUT="${4:-300}"; HEAP="${5:-9g}"
if [ -z "$CORPUS" ] || [ -z "$OUT" ]; then echo "usage: $0 CORPUS_DIR OUT_DIR [TASKS] [TIMEOUT_S] [HEAP]"; exit 2; fi
JAR="$(cd "$(dirname "$0")/.." && pwd)/proto.jar"
mkdir -p "$OUT"
run() { name="$1"; shift
  java -XX:+UseParallelGC -Xmx"$HEAP" -Xss512m -cp "$JAR" proto.Experiment "$CORPUS" "$OUT/$name.csv" \
    --select paper --ratios 10,30,50 --tasks "$TASKS" --timeout "$TIMEOUT" "$@" > "$OUT/$name.log" 2>&1
  echo "finished $name"
}
if [ -n "$SEQUENTIAL" ]; then
  run paper --paper-simplify; run simplify; run paper_surface --paper-simplify --surface; run simplify_surface --surface
else
  run paper --paper-simplify & run simplify & run paper_surface --paper-simplify --surface & run simplify_surface --surface &
  wait
fi
# a small batch with saved inputs and results, for the entailment check with a reasoner
java -XX:+UseParallelGC -Xmx"$HEAP" -Xss512m -cp "$JAR" proto.Experiment "$CORPUS" "$OUT/saved.csv" \
  --select paper --ratios 10,30,50 --tasks 5 --timeout "$TIMEOUT" --surface --save "$OUT/saved" > "$OUT/saved.log" 2>&1
echo "all done"
