#!/usr/bin/env python3
"""Runs Proto and LETHE on the same saved tasks, one process per task, and checks results with HermiT.

usage: python3 compare_tools.py --saved DIR --out DIR --proto-jar proto.jar [--lethe-jar lethe-runner.jar]
                                [--jobs N] [--timeout 300] [--heap 6g] [--no-entail]

DIR of --saved is what "proto.Experiment ... --save DIR" wrote: X.input.ofn per ontology and X.R.K.forget.txt
per task. Tools: proto_paper (--paper-simplify), proto (default simplification, --surface), lethe.
Writes OUT/runs.csv (one row per task and tool), OUT/entail.csv (one row per check) and prints a summary.
Can be interrupted and restarted; finished rows are skipped. Standard library only.
"""
import argparse, collections, concurrent.futures as cf, csv, json, os, subprocess, sys, threading, time

ap = argparse.ArgumentParser()
ap.add_argument("--saved", required=True); ap.add_argument("--out", required=True)
ap.add_argument("--proto-jar", required=True); ap.add_argument("--lethe-jar", default="")
ap.add_argument("--jobs", type=int, default=os.cpu_count() or 4)
ap.add_argument("--timeout", type=float, default=300); ap.add_argument("--heap", default="6g")
ap.add_argument("--no-entail", action="store_true"); ap.add_argument("--summary-only", action="store_true")
a = ap.parse_args()
os.makedirs(os.path.join(a.out, "results"), exist_ok=True)
lock = threading.Lock()
RUN_COLS = ["task", "corpus", "part", "ontology", "ratio", "k", "tool", "status", "success", "time_s", "wall_s",
            "definers_introduced", "definers_left", "result_axioms", "result_symbols", "result_role_depth",
            "result_inverse_restrictions", "blocked_by_test", "blocked_by_generation", "mixed_steps", "g",
            "g_initial", "definers_left_initial", "adaptive_rounds", "adaptive_stopped", "time_to_result_s"]
ENT_COLS = ["task", "check", "status", "checked", "entailed", "not_entailed", "skipped", "time_s"]

def tasks():
    out = []
    for f in sorted(os.listdir(a.saved)):
        if not f.endswith(".forget.txt"): continue
        stem = f[:-len(".forget.txt")]
        base, ratio, k = stem.rsplit(".", 2)
        if not os.path.exists(os.path.join(a.saved, base + ".input.ofn")): continue
        parts = base.split("_", 2)
        out.append(dict(task=stem, base=base, ratio=ratio, k=k, corpus=parts[0], part=parts[1] if len(parts) > 2 else "",
                        ontology=parts[2] if len(parts) > 2 else base))
    return out

def read(path, key):
    done = {}
    if os.path.exists(path):
        with open(path, encoding="utf-8") as fh:
            for r in csv.DictReader(fh): done[tuple(r[c] for c in key)] = r
    return done

def append(path, cols, row):
    with lock:
        new = not os.path.exists(path)
        with open(path, "a", encoding="utf-8", newline="") as fh:
            w = csv.DictWriter(fh, fieldnames=cols, extrasaction="ignore")
            if new: w.writeheader()
            w.writerow(row)

def java(args, limit):
    t0 = time.time()
    try:
        p = subprocess.run(["java", "-XX:+UseSerialGC", "-Xmx" + a.heap, "-Xss512m"] + args, stdout=subprocess.PIPE,
                           stderr=subprocess.PIPE, timeout=limit, universal_newlines=True, errors="replace")
    except subprocess.TimeoutExpired:
        return "timeout", None, time.time() - t0
    js = None
    for line in reversed(p.stdout.splitlines()):
        if line.startswith("{"):
            try: js = json.loads(line); break
            except ValueError: pass
    if js is None:
        return ("out_of_memory" if "OutOfMemoryError" in p.stderr else "stack_overflow" if "StackOverflowError" in p.stderr else "error"), None, time.time() - t0
    return js.get("status", "error"), js, time.time() - t0

def res(t, tool): return os.path.join(a.out, "results", t["task"] + "." + tool + ".ofn")

def run_tool(t, tool):
    inp = os.path.join(a.saved, t["base"] + ".input.ofn"); sym = os.path.join(a.saved, t["task"] + ".forget.txt")
    if tool == "lethe": cmd = ["-jar", a.lethe_jar, inp, sym, res(t, tool)]
    else: cmd = ["-jar", a.proto_jar, inp, sym, res(t, tool), "--timeout", str(int(a.timeout))] + (["--paper-simplify"] if tool == "proto_paper" else ["--surface"])
    status, js, wall = java(cmd, a.timeout + 60)
    row = dict(t, tool=tool, status=status, wall_s="%.3f" % wall, success="false")
    if js:
        row["time_s"] = js.get("time", "")
        if tool == "lethe":
            row["definers_left"] = js.get("result_helper_concepts", ""); row["result_axioms"] = js.get("result_axioms", "")
            if status == "success" and float(js.get("time", 0)) > a.timeout: row["status"] = status = "timeout"
            ok = status == "success" and js.get("result_helper_concepts", 1) == 0 and js.get("forgotten_symbols_left", 1) == 0
        else:
            for c, j in [("definers_introduced", "definers_introduced"), ("definers_left", "result_definers"), ("result_axioms", "result_clauses"),
                         ("result_symbols", "result_symbols"), ("result_role_depth", "result_role_depth"),
                         ("result_inverse_restrictions", "result_inverse_restrictions"), ("blocked_by_test", "blocked_by_test"),
                         ("blocked_by_generation", "blocked_by_generation"), ("mixed_steps", "mixed_steps"), ("g", "g"),
                         ("g_initial", "g_initial"), ("definers_left_initial", "definers_left_initial"), ("adaptive_rounds", "adaptive_rounds"),
                         ("adaptive_stopped", "adaptive_stopped"), ("time_to_result_s", "time_to_result")]:
                row[c] = js.get(j, "")
            ok = status == "success" and js.get("definer_free") is True
        row["success"] = "true" if ok else "false"
    append(os.path.join(a.out, "runs.csv"), RUN_COLS, row)

def run_check(t, check, prem, concl):
    status, js, wall = java(["-cp", a.lethe_jar, "EntailmentCheck", prem, concl], 900)
    row = dict(task=t["task"], check=check, status=status if js is None else js.get("status", "error"), time_s="%.1f" % wall)
    if js:
        for c in ("checked", "entailed", "not_entailed", "skipped"): row[c] = js.get(c, "")
    append(os.path.join(a.out, "entail.csv"), ENT_COLS, row)

def mean(xs): return sum(xs) / len(xs) if xs else float("nan")

def summary():
    runs = read(os.path.join(a.out, "runs.csv"), ("task", "tool"))
    by = collections.defaultdict(dict)
    for (task, tool), r in runs.items(): by[task][tool] = r
    tools = sorted({k[1] for k in runs})
    print("\n== outcomes (%d tasks)" % len(by))
    for tool in tools:
        rs = [r for (t, tl), r in runs.items() if tl == tool]
        print("   %-12s tasks %6d  success %6d (%.1f%%)  %s" % (tool, len(rs), sum(r["success"] == "true" for r in rs),
              100.0 * sum(r["success"] == "true" for r in rs) / max(1, len(rs)), dict(collections.Counter(r["status"] for r in rs))))
        left = [r for r in rs if r["status"] == "success" and r["success"] != "true"]
        print("   %-12s finished with definers or names left: %d" % ("", len(left)))
    for ptool in [t for t in tools if t.startswith("proto")]:
        if "lethe" not in tools: break
        print("\n== %s against lethe; times in seconds as reported by each tool (forgetting only)" % ptool)
        print("   %-11s %-5s %-8s %6s %6s %6s %6s | %8s %8s %8s | %8s %8s %8s | %7s %7s %7s" % ("corpus", "ratio", "part", "tasks", "P ok", "L ok", "both",
              "P own", "P both", "P pen.", "L own", "L both", "L pen.", "x own", "x both", "x pen."))
        groups = collections.defaultdict(list)
        for task, d in by.items():
            if ptool in d and "lethe" in d:
                r = d[ptool]
                for part in (r["part"], "ALL"): groups[(r["corpus"], r["ratio"], part)].append((d[ptool], d["lethe"]))
        tm = lambda r: float(r["time_s"] or 0)
        for key in sorted(groups):
            g = groups[key]
            po = [tm(p) for p, l in g if p["success"] == "true"]; lo = [tm(l) for p, l in g if l["success"] == "true"]
            pb = [tm(p) for p, l in g if p["success"] == "true" and l["success"] == "true"]
            lb = [tm(l) for p, l in g if p["success"] == "true" and l["success"] == "true"]
            pp = [tm(p) if p["success"] == "true" else a.timeout for p, l in g]; lp = [tm(l) if l["success"] == "true" else a.timeout for p, l in g]
            q = lambda x, y: x / y if y and y == y and y > 0 else float("nan")
            print("   %-11s %-5s %-8s %6d %6d %6d %6d | %8.3f %8.3f %8.3f | %8.3f %8.3f %8.3f | %7.1f %7.1f %7.1f" % (key[0][:11], key[1], key[2], len(g), len(po), len(lo), len(pb),
                  mean(po), mean(pb), mean(pp), mean(lo), mean(lb), mean(lp), q(mean(lo), mean(po)), q(mean(lb), mean(pb)), q(mean(lp), mean(pp))))
        print("   own: the tool's own successful tasks. both: tasks on which both succeeded. pen.: all tasks, a failed one counted as %.0f s." % a.timeout)
    for tool in [t for t in tools if t.startswith("proto")]:
        rs = [r for (t, tl), r in runs.items() if tl == tool and r["success"] == "true"]
        num = lambda c: [float(r[c]) for r in rs if r.get(c) not in (None, "")]
        if rs: print("\n== %s, successful results: mean axioms %.0f, symbols %.0f, role depth %.2f (max %.0f), inverse restrictions %.1f; results with an inverse restriction: %.1f%%" % (
            tool, mean(num("result_axioms")), mean(num("result_symbols")), mean(num("result_role_depth")), max(num("result_role_depth") or [0]),
            mean(num("result_inverse_restrictions")), 100.0 * mean([x > 0 for x in num("result_inverse_restrictions")])))
    ent = read(os.path.join(a.out, "entail.csv"), ("task", "check"))
    if ent:
        print("\n== entailment checks with HermiT")
        for check in sorted({k[1] for k in ent}):
            rs = [r for (t, c), r in ent.items() if c == check]
            done = [r for r in rs if r["status"] == "done"]
            full = sum(1 for r in done if r["not_entailed"] == "0")
            print("   %-28s checks %6d  finished %6d  every axiom entailed %6d  some axiom not entailed %5d  axioms checked %9d, not entailed %7d, skipped %6d  %s" % (
                  check, len(rs), len(done), full, len(done) - full, sum(int(r["checked"] or 0) for r in done), sum(int(r["not_entailed"] or 0) for r in done),
                  sum(int(r["skipped"] or 0) for r in done), dict(collections.Counter(r["status"] for r in rs if r["status"] != "done"))))

if not a.summary_only:
    ts = tasks()
    tools = ["proto", "proto_paper"] + (["lethe"] if a.lethe_jar else [])
    done = read(os.path.join(a.out, "runs.csv"), ("task", "tool"))
    todo = [(t, tool) for tool in tools for t in ts if (t["task"], tool) not in done]
    print("%d tasks, %d runs to do, %d jobs" % (len(ts), len(todo), a.jobs), flush=True)
    with cf.ThreadPoolExecutor(a.jobs) as ex:
        list(ex.map(lambda x: run_tool(*x), todo))
    if a.lethe_jar and not a.no_entail:
        runs = read(os.path.join(a.out, "runs.csv"), ("task", "tool"))
        edone = read(os.path.join(a.out, "entail.csv"), ("task", "check"))
        checks = []
        for t in ts:
            inp = os.path.join(a.saved, t["base"] + ".input.ofn")
            p = runs.get((t["task"], "proto"), {}).get("success") == "true"; l = runs.get((t["task"], "lethe"), {}).get("success") == "true"
            pp = runs.get((t["task"], "proto_paper"), {}).get("success") == "true"
            if p: checks.append((t, "input_entails_proto", inp, res(t, "proto")))
            if pp: checks.append((t, "input_entails_proto_paper", inp, res(t, "proto_paper")))
            if l: checks.append((t, "input_entails_lethe", inp, res(t, "lethe")))
            if p and l:
                checks.append((t, "proto_entails_lethe", res(t, "proto"), res(t, "lethe")))
                checks.append((t, "lethe_entails_proto", res(t, "lethe"), res(t, "proto")))
        checks = [c for c in checks if (c[0]["task"], c[1]) not in edone]
        print("%d entailment checks to do" % len(checks), flush=True)
        with cf.ThreadPoolExecutor(a.jobs) as ex:
            list(ex.map(lambda x: run_check(*x), checks))
summary()
