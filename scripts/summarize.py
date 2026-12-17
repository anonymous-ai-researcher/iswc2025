#!/usr/bin/env python3
"""Prints, for every CSV written by proto.Experiment, outcome counts and definer-free rates.
usage: python3 scripts/summarize.py OUT_DIR/paper.csv OUT_DIR/taut.csv ...   (standard library only)"""
import csv, sys, collections

def pct(a, b): return "%.1f%%" % (100.0 * a / b) if b else "n/a"

for path in sys.argv[1:]:
    rows = list(csv.DictReader(open(path, encoding="utf-8")))
    ok = [r for r in rows if r["status"] == "success"]
    free = [r for r in ok if r["definer_free"] == "true"]
    print("== %s: %d ontologies, %d tasks" % (path, len({r["file"] for r in rows}), len(rows)))
    print("   status:", dict(collections.Counter(r["status"] for r in rows)))
    print("   definer-free: %d of %d finished (%s); of all tasks %s" % (len(free), len(ok), pct(len(free), len(ok)), pct(len(free), len(rows))))
    groups = collections.defaultdict(lambda: [0, 0, 0])
    for r in rows:
        parts = r["file"].replace("\\", "/").split("/")
        key = (parts[0], parts[1] if len(parts) > 2 else "", r["ratio"])
        g = groups[key]; g[0] += 1
        if r["status"] == "success":
            g[1] += 1
            if r["definer_free"] == "true": g[2] += 1
    for key in sorted(groups):
        n, s, f = groups[key]
        print("   %-12s %-8s %3s%%  tasks %6d  finished %6d  definer-free %6d (%s of finished)" % (key + (n, s, f, pct(f, s))))
    print("   tasks blocked by the test: %d, by the generation bound: %d" % (
        sum(1 for r in ok if int(r["blocked_by_test"]) > 0), sum(1 for r in ok if int(r["blocked_by_generation"]) > 0)))
    print("   elimination steps: %d, with both exists R.X and exists R.not X premises: %d" % (
        sum(int(r["elimination_steps"]) for r in ok), sum(int(r["mixed_steps"]) for r in ok)))
    t = sorted(float(r["time_s"]) for r in ok)
    if t: print("   time of finished tasks: mean %.4f s, median %.4f s, max %.2f s" % (sum(t) / len(t), t[len(t) // 2], t[-1]))
    if ok and ok[0].get("adaptive_rounds") not in (None, ""):
        ad = [r for r in ok if int(r["adaptive_rounds"] or 0) > 0 or r.get("adaptive_stopped")]
        first = sum(1 for r in ok if int(r["definers_left_initial"] or 0) == 0)
        print("   adaptive bound: definer-free after the first round %d, after the last round %d; tasks with extra rounds %d;"
              " rounds stopped early: %s" % (first, len(free), len(ad), dict(collections.Counter(r["adaptive_stopped"] for r in ok if r.get("adaptive_stopped")))))
        gs = collections.Counter(int(r["g"]) for r in free if int(r["g"]) != int(r["g_initial"]))
        if gs: print("   final g of tasks that became definer-free only with a larger g:", dict(sorted(gs.items())))
        tr = sorted(float(r["time_to_result_s"]) for r in ok if r.get("time_to_result_s"))
        if tr: print("   time to the returned result: mean %.4f s, median %.4f s, max %.2f s (time_s also counts a last round that was cut off)" % (sum(tr) / len(tr), tr[len(tr) // 2], tr[-1]))
    per = collections.defaultdict(lambda: [0, 0])
    for r in rows:
        per[r["file"]][0] += 1
        if r["status"] == "success" and r["definer_free"] == "true": per[r["file"]][1] += 1
    print("   ontologies on which every task ended definer-free: %d of %d" % (sum(1 for a, b in per.values() if a == b), len(per)))
