package proto;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Batch runner for experiments: for every ontology below a directory and every forgetting ratio, it
 * draws forgetting signatures at random, runs Algorithm 1 and appends one line per task to a CSV file.
 *
 * <pre>
 *   java -cp proto.jar proto.Experiment CORPUS_DIR OUT.csv [options]
 *
 *   --ratios 10,30,50   percentages of the concept names to forget (default 10,30,50)
 *   --tasks N           forgetting signatures per ontology and ratio (default 100)
 *   --seed N            seed of the random choice (default 1); the signature of task k of an ontology
 *                       depends only on the seed, the file name, the ratio and k
 *   --timeout S         time limit per task in seconds (default 300)
 *   --g N               generation bound (default: the role depth of the input, or 1)
 *   --adaptive-g M      see Main
 *   --lifo, --purity, --surface, --paper-simplify   as on the command line of proto.jar
 *   --select paper      run only the ontologies that meet the selection of the paper: 10 to 10,000 concept
 *                       inclusions, some role restriction, no cyclic concept definitions
 *   --select cyclic     run only the ontologies that meet the first two conditions and have cyclic definitions
 *   --list FILE         run only the ontologies whose file name is a line of FILE
 *   --max-inclusions N  skip ontologies with more concept inclusions (default: no limit)
 *   --max-symbols N     stop a task with status "limit" when the clause set, written out, has more than N
 *                       symbols, or one step would produce more than N clauses (default 20,000,000; 0: no limit)
 *   --save DIR          write the result of every finished task to DIR as functional syntax, together
 *                       with the ALCI fragment of every ontology (for entailment checks with a reasoner)
 *   --stats-only        write only the statistics of the ontologies (one line each), run nothing
 * </pre>
 *
 * The run can be interrupted and started again with the same arguments: tasks that are already in
 * OUT.csv are skipped. Time is the time of forgetting only (without reading the file); memory is the
 * peak of the used Java heap during the task. Run the JVM with a fixed heap, for instance -Xmx9g.
 */
public final class Experiment {
    public static void main(String[] args) throws Exception {
        List<String> pos = new ArrayList<>();
        int[] ratios = {10, 30, 50};
        boolean conj = false;
        int tasks = 100, g = 0, adaptiveMax = 0, maxInclusions = Integer.MAX_VALUE;
        long maxSymbols = 20_000_000L;
        long seed = 1;
        double timeout = 300;
        boolean lifo = false, purity = false, surface = false, paperSimplify = false, statsOnly = false;
        String list = null, save = null, selection = "all";
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--ratios": { String[] p = args[++i].split(","); ratios = new int[p.length]; for (int k = 0; k < p.length; k++) ratios[k] = Integer.parseInt(p[k].trim()); break; }
                case "--tasks": tasks = Integer.parseInt(args[++i]); break;
                case "--seed": seed = Long.parseLong(args[++i]); break;
                case "--timeout": timeout = Double.parseDouble(args[++i]); break;
                case "--g": g = Integer.parseInt(args[++i]); break;
                case "--adaptive-g": adaptiveMax = Integer.parseInt(args[++i]); break;
                case "--conj": conj = true; break;
                case "--lifo": lifo = true; break;
                case "--purity": purity = true; break;
                case "--surface": surface = true; break;
                case "--paper-simplify": paperSimplify = true; break;
                case "--taut": break;
                case "--list": list = args[++i]; break;
                case "--max-inclusions": maxInclusions = Integer.parseInt(args[++i]); break;
                case "--save": save = args[++i]; break;
                case "--max-symbols": maxSymbols = Long.parseLong(args[++i]); break;
                case "--stats-only": statsOnly = true; break;
                case "--select": selection = args[++i]; break;
                default: pos.add(args[i]);
            }
        }
        if (pos.size() != 2) { System.err.println("usage: java -cp proto.jar proto.Experiment CORPUS_DIR OUT.csv [options]   (see the README)"); System.exit(2); }
        File root = new File(pos.get(0)), csv = new File(pos.get(1));
        Set<String> wanted = null;
        if (list != null) { wanted = new HashSet<>(); for (String l : Files.readAllLines(new File(list).toPath(), StandardCharsets.UTF_8)) if (!l.trim().isEmpty()) wanted.add(l.trim()); }
        List<File> files = new ArrayList<>();
        collect(root, files);
        Collections.sort(files);
        if (save != null) new File(save).mkdirs();

        String header = statsOnly
                ? "file,status,logical_axioms,inclusions,dropped_axioms,concept_names,role_names,symbols,role_depth,has_role_restriction,uses_inverse_roles,cyclic_definitions,role_cycle,eligible"
                : "file,ratio,task,status,names_requested,names_eliminated,g,time_s,peak_heap_mb,definer_free,result_definers,"
                + "definers_introduced,definers_from_clausification,definers_eliminated,blocked_by_test,blocked_by_generation,"
                + "max_generation_introduced,max_generation_eliminated,elimination_steps,mixed_steps,"
                + "input_inclusions,input_clauses,input_symbols,input_role_depth,input_uses_inverse,"
                + "result_clauses,result_symbols,result_role_depth,result_inverse_restrictions,"
                + "g_initial,definers_left_initial,adaptive_rounds,adaptive_stopped,time_to_result_s";
        Set<String> done = new HashSet<>();
        if (csv.exists()) for (String l : Files.readAllLines(csv.toPath(), StandardCharsets.UTF_8)) {
            String[] p = l.split(",");
            if (p.length >= 3) done.add(statsOnly ? p[0] : p[0] + "," + p[1] + "," + p[2]);
        }
        try (BufferedWriter w = Files.newBufferedWriter(csv.toPath(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            if (done.isEmpty()) { w.write(header); w.newLine(); w.flush(); }
            for (File file : files) {
                String rel = root.toPath().relativize(file.toPath()).toString().replace('\\', '/').replace(",", "_");
                if (wanted != null && !wanted.contains(file.getName()) && !wanted.contains(rel)) continue;
                if (statsOnly && done.contains(rel)) continue;
                Ontology o;
                try { o = OntologyIO.read(file); }
                catch (Exception | StackOverflowError e) {
                    if (statsOnly) { w.write(rel + ",unreadable"); w.newLine(); w.flush(); }
                    System.err.println("cannot read " + rel + ": " + e);
                    continue;
                }
                if (statsOnly) {
                    w.write(String.format(Locale.ROOT, "%s,ok,%d,%d,%d,%d,%d,%d,%d,%b,%b,%b,%b,%b", rel, o.logicalAxioms, o.inclusions.size(),
                            o.droppedTotal(), o.conceptNames().size(), o.roleNames().size(), o.size(), o.roleDepth(),
                            o.hasRestriction(), o.usesInverse(), o.hasCyclicDefinitions(), hasRoleCycle(o), eligible(o)));
                    w.newLine(); w.flush();
                    continue;
                }
                if (o.inclusions.size() > maxInclusions || o.conceptNames().isEmpty()) continue;
                if (selection.equals("paper") && !eligible(o)) continue;
                if (selection.equals("cyclic") && !(o.inclusions.size() >= 10 && o.inclusions.size() <= 10000
                        && (o.hasRestriction() || o.usesInverse()) && o.hasCyclicDefinitions())) continue;
                List<String> all = new ArrayList<>(o.conceptNames());
                Collections.sort(all);
                if (save != null) {
                    File inFile = new File(save, rel.replace('/', '_') + ".input.ofn");
                    if (!inFile.exists()) writeInput(o, inFile);
                }
                for (int ratio : ratios) {
                    int k = Math.max(1, (int) Math.round(all.size() * ratio / 100.0));
                    for (int t = 0; t < tasks; t++) {
                        String key = rel + "," + ratio + "," + t;
                        if (done.contains(key)) continue;
                        List<String> names = new ArrayList<>(all);
                        Collections.shuffle(names, new Random(seed * 1_000_003L + 31L * (file.getName().hashCode() * 131L + ratio) + t));
                        List<String> forget = new ArrayList<>(names.subList(0, k));
                        Collections.sort(forget);
                        Forgetter.Options opt = new Forgetter.Options();
                        opt.generationBound = g; opt.adaptiveMax = adaptiveMax; opt.conjunctFillers = conj; opt.lifo = lifo; opt.purity = purity; opt.surface = surface; opt.paperSimplify = paperSimplify;
                        opt.maxSymbols = maxSymbols; opt.maxConclusions = maxSymbols;
                        System.gc();
                        for (MemoryPoolMXBean p : ManagementFactory.getMemoryPoolMXBeans()) if (p.getType() == MemoryType.HEAP) p.resetPeakUsage();
                        long t0 = System.nanoTime();
                        opt.deadline = t0 + (long) (timeout * 1e9);
                        String status = "success";
                        Proto.Run run = null;
                        try { run = Proto.forget(o, forget, opt); }
                        catch (Forgetter.Timeout e) { status = "timeout"; }
                        catch (Forgetter.LimitReached e) { status = "limit"; }
                        catch (OutOfMemoryError e) { status = "out_of_memory"; }
                        catch (StackOverflowError e) { status = "stack_overflow"; }
                        catch (RuntimeException e) { status = "error:" + e.getClass().getSimpleName(); System.err.println(key + ": " + e); }
                        double time = (System.nanoTime() - t0) / 1e9;
                        double heap = Main.peakMemoryMb();
                        StringBuilder sb = new StringBuilder();
                        sb.append(key).append(',').append(status).append(',').append(k).append(',');
                        if (run == null) {
                            sb.append(",,").append(String.format(Locale.ROOT, "%.4f,%.1f", time, heap));
                        } else {
                            Forgetter.Result r = run.result;
                            int depth = 0; long inv = 0;
                            for (Term c : r.clauses.all()) { depth = Math.max(depth, c.depth); inv += Main.inverseRestrictions(c); }
                            sb.append(String.format(Locale.ROOT, "%d,%d,%.4f,%.1f,%b,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%b,%d,%d,%d,%d",
                                    r.namesEliminated, r.g, time, heap, r.definerFree(), r.definersLeft.size(),
                                    r.definersIntroduced, r.definersFromClausification, r.definersEliminated, r.blockedByTest, r.blockedByGeneration,
                                    r.maxGenerationIntroduced, r.maxGenerationEliminated, r.eliminationSteps, r.mixedSteps,
                                    o.inclusions.size(), r.clausesAfterClausification, r.symbolsAfterClausification, r.inputRoleDepth, o.usesInverse(),
                                    r.clauses.size(), r.clauses.symbolCount(), depth, inv));
                            sb.append(String.format(Locale.ROOT, ",%d,%d,%d,%s,%.4f", r.gInitial, r.definersLeftInitial, r.adaptiveRounds,
                                    r.adaptiveStopped == null ? "" : r.adaptiveStopped, (r.resultReadyAt - t0) / 1e9));
                            if (save != null) {
                                String base = rel.replace('/', '_') + "." + ratio + "." + t;
                                OntologyIO.writeFunctional(run.factory, r.clauses, o.iri, new File(save, base + ".result.ofn"));
                                Files.write(new File(save, base + ".forget.txt").toPath(), forget, StandardCharsets.UTF_8);
                            }
                        }
                        w.write(sb.toString()); w.newLine(); w.flush();
                    }
                }
                System.err.println("done " + rel);
            }
        }
    }

    /**
     * The selection of the paper (Section 6, Corpora): the ALCI fragment has between 10 and 10,000
     * concept inclusions, it contains a role restriction (inverse roles occur only in role
     * restrictions), and it has no cyclic concept definitions ({@link Ontology#hasCyclicDefinitions()}).
     */
    static boolean eligible(Ontology o) {
        return o.inclusions.size() >= 10 && o.inclusions.size() <= 10000 && (o.hasRestriction() || o.usesInverse())
                && !o.hasCyclicDefinitions();
    }

    private static void collect(File f, List<File> out) {
        if (f.isDirectory()) { File[] fs = f.listFiles(); if (fs != null) for (File k : fs) collect(k, out); return; }
        String n = f.getName();
        if (n.startsWith(".") || n.startsWith("._")) return;
        if (n.endsWith(".owl") || n.endsWith(".xml") || n.endsWith(".ofn") || n.endsWith(".dl")) out.add(f);
    }

    /** Writes the ALCI fragment of the ontology, as it is given to the algorithm, in functional syntax. */
    static void writeInput(Ontology o, File file) throws IOException {
        TermFactory f = new TermFactory();
        ClauseSet in = new ClauseSet(f);
        for (Term ax : o.toTerms(f)) in.add0(ax);
        OntologyIO.writeFunctional(f, in, o.iri, file);
    }

    /**
     * A role cycle. Take the graph whose nodes are the concept names and which has, for every clause of
     * the clausal form, an edge from every concept name that occurs negatively in the clause to every
     * concept name that occurs positively in it (the clause states that the former bound the latter).
     * An edge is a role edge if one of the two occurrences lies inside a role restriction. The ontology
     * has a role cycle if some cycle of the graph contains a role edge. For instance,
     * {A SubClassOf exists r.B, B SubClassOf A} has one, and {A SubClassOf B, B SubClassOf A} has none.
     * This is a syntactic indication of inputs on which blocking can occur. It is reported for
     * information and is not used by the algorithm.
     */
    static boolean hasRoleCycle(Ontology o) {
        TermFactory f = new TermFactory();
        List<Term> clauses = new ArrayList<>();
        Clausifier cl = new Clausifier(f);
        for (Term ax : o.toTerms(f)) cl.clausify(ax, -1, clauses, new ArrayList<>());
        int n = f.conceptCount();
        Map<Integer, Set<Integer>> edges = new HashMap<>();
        List<int[]> roleEdges = new ArrayList<>();
        for (Term c : clauses) {
            // occurrences: name -> 1 if some occurrence is outside all restrictions, 2 if some is inside one, 3 if both
            Map<Integer, Integer> neg = new HashMap<>(), pos = new HashMap<>();
            occurrences(c, false, neg, pos);
            for (Map.Entry<Integer, Integer> a : neg.entrySet()) for (Map.Entry<Integer, Integer> b : pos.entrySet()) {
                edges.computeIfAbsent(a.getKey(), k -> new HashSet<>()).add(b.getKey());
                if ((a.getValue() & 2) != 0 || (b.getValue() & 2) != 0) roleEdges.add(new int[]{a.getKey(), b.getKey()});
            }
        }
        int[] comp = scc(n, edges);
        for (int[] e : roleEdges) if (comp[e[0]] == comp[e[1]]) return true;
        return false;
    }

    private static void occurrences(Term t, boolean deep, Map<Integer, Integer> neg, Map<Integer, Integer> pos) {
        if (t.kind == Term.POS) pos.merge(t.sym, deep ? 2 : 1, (x, y) -> x | y);
        else if (t.kind == Term.NEG) neg.merge(t.sym, deep ? 2 : 1, (x, y) -> x | y);
        else for (Term k : t.kids) occurrences(k, deep || t.isRestriction(), neg, pos);
    }

    /** strongly connected components (iterative Tarjan); returns the component number of every node */
    private static int[] scc(int n, Map<Integer, Set<Integer>> edges) {
        int[] index = new int[n], low = new int[n], comp = new int[n];
        Arrays.fill(index, -1); Arrays.fill(comp, -1);
        boolean[] on = new boolean[n];
        int[] stack = new int[n]; int sp = 0, counter = 0, comps = 0;
        for (int s = 0; s < n; s++) {
            if (index[s] != -1) continue;
            List<int[]> call = new ArrayList<>();          // node, position in its successor list
            List<List<Integer>> succs = new ArrayList<>();
            call.add(new int[]{s, 0}); succs.add(new ArrayList<>(edges.getOrDefault(s, Collections.emptySet())));
            index[s] = low[s] = counter++; stack[sp++] = s; on[s] = true;
            while (!call.isEmpty()) {
                int[] top = call.get(call.size() - 1);
                List<Integer> su = succs.get(succs.size() - 1);
                if (top[1] < su.size()) {
                    int v = su.get(top[1]++);
                    if (index[v] == -1) {
                        index[v] = low[v] = counter++; stack[sp++] = v; on[v] = true;
                        call.add(new int[]{v, 0}); succs.add(new ArrayList<>(edges.getOrDefault(v, Collections.emptySet())));
                    } else if (on[v]) low[top[0]] = Math.min(low[top[0]], index[v]);
                } else {
                    int u = top[0];
                    if (low[u] == index[u]) { int v; do { v = stack[--sp]; on[v] = false; comp[v] = comps; } while (v != u); comps++; }
                    call.remove(call.size() - 1); succs.remove(succs.size() - 1);
                    if (!call.isEmpty()) { int p = call.get(call.size() - 1)[0]; low[p] = Math.min(low[p], low[u]); }
                }
            }
        }
        return comp;
    }
}
