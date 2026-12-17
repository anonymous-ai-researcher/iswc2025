package proto;

import java.io.File;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Command line of Proto.
 *
 * <pre>
 *   java -jar proto.jar ONTOLOGY SYMBOLS OUT [options]
 *   java -jar proto.jar ONTOLOGY --forget A,B,C OUT [options]
 *   java -jar proto.jar --gui
 * </pre>
 *
 * ONTOLOGY  OWL/XML, OWL 2 functional syntax, or the text notation (see DLParser)
 * SYMBOLS   a file with one concept name (full IRI) per line: the names to forget, in this order
 * OUT       the result; functional syntax, or the text notation if the name ends in .txt or .dl; "-" for none
 *
 * Options
 *   --g N           generation bound (default: the role depth of the input, or 1)
 *   --adaptive-g M  an extension: while definers are blocked by g, double g and continue, up to M;
 *                   a round that times out or reaches the size limit falls back to the previous round
 *   --lifo          process the most recently introduced definer first (default: in the order of introduction)
 *   --purity        apply the purity check of Section 5.2 before a name is normalized (not part of Algorithm 1)
 *   --paper-simplify  apply only the Simplify rules of the paper (no complementary role restrictions, no subsumption deletion)
 *   --surface       an extension, not part of the paper: rewrite C or (forall R.Y) into Y or (forall R^-.C)
 *                   instead of introducing a definer for Y, when the name occurs only in Y and Y is no conjunction
 *   --timeout S     stop after S seconds of forgetting
 *   --max-symbols N stop when the clause set has more than N symbols
 *   --trace         print every step to standard error
 *   --print         print the result in the notation of the paper to standard output
 *
 * One line of JSON with the outcome is printed to standard output (after the result, if --print is given).
 */
public final class Main {
    public static void main(String[] args) throws Exception {
        if (args.length == 0 || args[0].equals("--gui")) { Gui.launch(); return; }
        if (args[0].equals("-h") || args[0].equals("--help")) { usage(); return; }
        List<String> positional = new ArrayList<>();
        Forgetter.Options opt = new Forgetter.Options();
        String forgetList = null;
        boolean print = false;
        double timeout = 0;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--g": opt.generationBound = Integer.parseInt(args[++i]); break;
                case "--adaptive-g": opt.adaptiveMax = Integer.parseInt(args[++i]); break;
                case "--adaptive-growth": opt.adaptiveGrowth = Double.parseDouble(args[++i]); break;
                case "--conj": opt.conjunctFillers = true; break;
                case "--no-block-test": opt.noBlockTest = true; break;
                case "--lifo": opt.lifo = true; break;
                case "--purity": opt.purity = true; break;
                case "--surface": opt.surface = true; break;
                case "--paper-simplify": opt.paperSimplify = true; break;
                case "--taut": break;   // older name of what is now the default
                case "--timeout": timeout = Double.parseDouble(args[++i]); break;
                case "--max-symbols": opt.maxSymbols = Long.parseLong(args[++i]); break;
                case "--trace": opt.trace = new PrintStream(System.err, true, "UTF-8"); break;
                case "--print": print = true; break;
                case "--forget": forgetList = args[++i]; break;
                default:
                    if (args[i].startsWith("--")) { System.err.println("unknown option " + args[i]); usage(); System.exit(2); }
                    positional.add(args[i]);
            }
        }
        int need = forgetList == null ? 3 : 2;
        if (positional.size() != need) { usage(); System.exit(2); }
        File in = new File(positional.get(0));
        String outName = positional.get(need - 1);

        PrintStream out = new PrintStream(System.out, true, "UTF-8");
        Map<String, Object> json = new LinkedHashMap<>();
        try {
            long t0 = System.nanoTime();
            Ontology o = OntologyIO.read(in);
            double parse = (System.nanoTime() - t0) / 1e9;
            List<String> forget = new ArrayList<>();
            if (forgetList != null) { for (String s : forgetList.split(",")) if (!s.trim().isEmpty()) forget.add(s.trim()); }
            else for (String line : Files.readAllLines(new File(positional.get(1)).toPath(), StandardCharsets.UTF_8)) {
                String s = line.trim();
                if (s.startsWith("<") && s.endsWith(">")) s = s.substring(1, s.length() - 1);
                if (!s.isEmpty() && !s.startsWith("#")) forget.add(s);
            }
            json.put("status", "success");
            json.put("input_logical_axioms", o.logicalAxioms);
            json.put("input_inclusions", o.inclusions.size());
            json.put("input_dropped_axioms", o.droppedTotal());
            json.put("input_symbols", o.size());
            json.put("input_concept_names", o.conceptNames().size());
            json.put("input_role_names", o.roleNames().size());
            json.put("input_role_depth", o.roleDepth());
            json.put("input_uses_inverse_roles", o.usesInverse());
            json.put("symbols_requested", forget.size());

            if (timeout > 0) opt.deadline = System.nanoTime() + (long) (timeout * 1e9);
            long t1 = System.nanoTime();
            Proto.Run run;
            try {
                run = Proto.forget(o, forget, opt);
            } catch (Forgetter.Timeout e) {
                json.put("status", "timeout"); json.put("time", (System.nanoTime() - t1) / 1e9);
                out.println(toJson(json)); System.exit(3); return;
            } catch (Forgetter.LimitReached e) {
                json.put("status", "limit"); json.put("message", e.getMessage()); json.put("time", (System.nanoTime() - t1) / 1e9);
                out.println(toJson(json)); System.exit(3); return;
            } catch (OutOfMemoryError e) {
                json.put("status", "out_of_memory"); json.put("time", (System.nanoTime() - t1) / 1e9);
                out.println(toJson(json)); System.exit(3); return;
            }
            double time = (System.nanoTime() - t1) / 1e9;
            Forgetter.Result r = run.result;
            TermFactory f = run.factory;

            int depth = 0; long inverse = 0;
            for (Term c : r.clauses.all()) { depth = Math.max(depth, c.depth); inverse += inverseRestrictions(c); }
            json.put("time", time);
            json.put("parse_time", parse);
            json.put("symbols_found", forget.size() - run.unknown.size());
            json.put("g", r.g);
            json.put("g_initial", r.gInitial);
            json.put("definers_left_initial", r.definersLeftInitial);
            json.put("adaptive_rounds", r.adaptiveRounds);
            json.put("time_to_result", (r.resultReadyAt - t1) / 1e9);
            if (r.adaptiveStopped != null) json.put("adaptive_stopped", r.adaptiveStopped);
            json.put("clauses_after_clausification", r.clausesAfterClausification);
            json.put("names_eliminated", r.namesEliminated);
            json.put("elimination_steps", r.eliminationSteps);
            json.put("mixed_steps", r.mixedSteps);
            json.put("definers_introduced", r.definersIntroduced);
            json.put("definers_from_clausification", r.definersFromClausification);
            json.put("definers_eliminated", r.definersEliminated);
            json.put("definers_vanished", r.definersVanished);
            json.put("blocked_by_test", r.blockedByTest);
            json.put("blocked_by_generation", r.blockedByGeneration);
            json.put("max_generation_introduced", r.maxGenerationIntroduced);
            json.put("max_generation_eliminated", r.maxGenerationEliminated);
            json.put("purity_replacements", r.purityReplacements);
            json.put("result_clauses", r.clauses.size());
            json.put("result_symbols", r.clauses.symbolCount());
            json.put("result_role_depth", depth);
            json.put("result_inverse_restrictions", inverse);
            json.put("result_definers", r.definersLeft.size());
            json.put("definer_free", r.definerFree());
            json.put("forgotten_symbols_left", 0);
            json.put("peak_memory_mb", peakMemoryMb());

            if (!outName.equals("-")) {
                File of = new File(outName);
                if (outName.endsWith(".txt") || outName.endsWith(".dl")) OntologyIO.writeText(f, r.clauses, of);
                else OntologyIO.writeFunctional(f, r.clauses, o.iri, of);
            }
            if (print) {
                List<String> lines = new ArrayList<>();
                for (Term c : r.clauses.all()) lines.add(OntologyIO.inclusion(f, c));
                java.util.Collections.sort(lines);
                for (String l : lines) out.println(l);
            }
            out.println(toJson(json));
        } catch (Exception e) {
            json.put("status", "error");
            json.put("message", String.valueOf(e));
            out.println(toJson(json));
            System.exit(1);
        }
    }

    static long inverseRestrictions(Term t) {
        long n = t.isRestriction() && TermFactory.isInverse(t.sym) ? 1 : 0;
        for (Term k : t.kids) n += inverseRestrictions(k);
        return n;
    }

    static double peakMemoryMb() {
        long bytes = 0;
        for (MemoryPoolMXBean p : ManagementFactory.getMemoryPoolMXBeans())
            if (p.getType() == MemoryType.HEAP && p.getPeakUsage() != null) bytes += p.getPeakUsage().getUsed();
        return Math.round(bytes / 1048576.0 * 10) / 10.0;
    }

    static String toJson(Map<String, Object> m) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append('"').append(e.getKey()).append("\":");
            Object v = e.getValue();
            if (v instanceof Number || v instanceof Boolean) {
                if (v instanceof Double) sb.append(String.format(java.util.Locale.ROOT, "%.4f", (Double) v)); else sb.append(v);
            } else sb.append('"').append(String.valueOf(v).replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")).append('"');
        }
        return sb.append('}').toString();
    }

    static void usage() {
        System.err.println("usage: java -jar proto.jar ONTOLOGY SYMBOLS OUT [--g N] [--adaptive-g M] [--adaptive-growth F] [--conj] [--lifo] [--purity] [--surface] [--paper-simplify] [--timeout S] [--max-symbols N] [--trace] [--print]");
        System.err.println("       java -jar proto.jar ONTOLOGY --forget A,B OUT [options]");
        System.err.println("       java -jar proto.jar --gui      (also when started without arguments)");
        System.err.println("ONTOLOGY: OWL/XML, OWL 2 functional syntax, or the text notation. SYMBOLS: one concept name per line.");
        System.err.println("OUT: functional syntax (.ofn) or the text notation (.txt, .dl); \"-\" writes no file.");
    }
}
