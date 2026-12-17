#!/bin/sh
# Runs one configuration on every ontology that meets the selection of the paper, split over several
# processes (the runner is single-threaded, so this is what makes the full experiment feasible).
# Set SELECT=cyclic for the ontologies with cyclic definitions instead (default: paper).
# usage: scripts/run-full.sh CORPUS_DIR OUT_DIR NAME SHARDS TASKS TIMEOUT_S HEAP [options of proto.Experiment]
# example: scripts/run-full.sh /data/test_forgetting out/full simplify_surface 32 100 300 6g --surface
# Writes OUT_DIR/NAME.part_K.csv while running and OUT_DIR/NAME.csv at the end. Can be interrupted and
# restarted with the same arguments; finished tasks are skipped. The tasks of an ontology do not depend
# on the number of shards.
set -e
CORPUS="$1"; OUT="$2"; NAME="$3"; SHARDS="$4"; TASKS="$5"; TIMEOUT="$6"; HEAP="$7"
if [ -z "$HEAP" ]; then echo "usage: $0 CORPUS_DIR OUT_DIR NAME SHARDS TASKS TIMEOUT_S HEAP [options]"; exit 2; fi
shift 7
JAR="$(cd "$(dirname "$0")/.." && pwd)/proto.jar"
mkdir -p "$OUT/lists"
if [ ! -s "$OUT/lists/stats.csv" ]; then
  java -cp "$JAR" proto.Experiment "$CORPUS" "$OUT/lists/stats.csv" --stats-only > "$OUT/lists/stats.log" 2>&1
fi
# eligible ontologies, largest first, dealt out in turn so that every shard gets a similar load
if [ "${SELECT:-paper}" = "cyclic" ]; then
  # 10 to 10,000 CIs, a role restriction, cyclic definitions (columns: inclusions 4, has_role_restriction 10, cyclic_definitions 12)
  awk -F, 'NR>1 && $2=="ok" && $4>=10 && $4<=10000 && $10=="true" && $12=="true"' "$OUT/lists/stats.csv" | sort -t, -k4,4nr | cut -d, -f1 | sed 's#.*/##' > "$OUT/lists/eligible.$NAME.txt"
else
  grep ",true$" "$OUT/lists/stats.csv" | sort -t, -k4,4nr | cut -d, -f1 | sed 's#.*/##' > "$OUT/lists/eligible.$NAME.txt"
fi
k=0; while [ $k -lt "$SHARDS" ]; do : > "$OUT/lists/$NAME.shard_$k.txt"; k=$((k+1)); done
i=0; while IFS= read -r f; do echo "$f" >> "$OUT/lists/$NAME.shard_$((i % SHARDS)).txt"; i=$((i+1)); done < "$OUT/lists/eligible.$NAME.txt"
echo "$i ontologies in $SHARDS shards"
k=0; while [ $k -lt "$SHARDS" ]; do
  java -XX:+UseParallelGC -XX:ParallelGCThreads=2 -Xmx"$HEAP" -Xss512m -cp "$JAR" proto.Experiment "$CORPUS" "$OUT/$NAME.part_$k.csv" \
    --select "${SELECT:-paper}" --list "$OUT/lists/$NAME.shard_$k.txt" --ratios 10,30,50 --tasks "$TASKS" --timeout "$TIMEOUT" "$@" \
    > "$OUT/$NAME.part_$k.log" 2>&1 &
  k=$((k+1))
done
wait
head -1 "$OUT/$NAME.part_0.csv" > "$OUT/$NAME.csv"
k=0; while [ $k -lt "$SHARDS" ]; do tail -n +2 "$OUT/$NAME.part_$k.csv" >> "$OUT/$NAME.csv"; k=$((k+1)); done
echo "all done: $NAME, $(($(wc -l < "$OUT/$NAME.csv") - 1)) tasks"
