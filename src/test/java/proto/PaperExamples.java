package proto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * Every example of the paper, with the output that the paper states. Run: java proto.PaperExamples
 * The program prints one line per check and ends with ALL PASS, or exits with status 1.
 */
public final class PaperExamples {
    private static int failures = 0, checks = 0;

    private static Forgetter.Options opts(int g) {
        Forgetter.Options o = new Forgetter.Options();
        o.generationBound = g;
        return o;
    }

    private static Proto.Run run(String ontology, String forget, Forgetter.Options o) {
        return Proto.forget(DLParser.parse(ontology), Arrays.asList(forget.trim().split("\\s*,\\s*")), o);
    }

    /** the clauses, each written through the same parser and printer, sorted */
    private static List<String> canon(String... clauses) {
        TermFactory f = new TermFactory();
        List<String> out = new ArrayList<>();
        for (String c : clauses) out.add(f.show(Ontology.nnf(f, DLParser.concept(c), true)));
        Collections.sort(out);
        return out;
    }

    private static void check(String what, Object expected, Object actual) {
        checks++;
        boolean ok = expected.equals(actual);
        if (!ok) failures++;
        System.out.println((ok ? "OK    " : "FAIL  ") + what);
        if (!ok) { System.out.println("        expected: " + expected); System.out.println("        actual:   " + actual); }
    }

    public static void main(String[] args) {
        // the outputs stated in the paper are those of the paper's own Simplify; "extended" runs the default instead
        TermFactory.DEFAULT_EXTENDED = args.length > 0 && args[0].equals("extended");
        // ---------------------------------------------------------------- Example 1 (Section 1)
        {
            StringBuilder sb = new StringBuilder("A1 <= some r.A100\n");
            for (int i = 0; i <= 99; i++) sb.append("A").append(i).append(" <= A").append(i + 1).append("\n");
            StringBuilder fs = new StringBuilder();
            for (int i = 1; i <= 99; i++) fs.append(i > 1 ? "," : "").append("A").append(i);
            Proto.Run r = run(sb.toString(), fs.toString(), opts(0));
            check("Example 1: forgetting A1,...,A99 gives A0 <= A100 and A0 <= some r.A100",
                    canon("not A0 or A100", "not A0 or some r.A100"), r.clauseStrings());
            check("Example 1: no definer is introduced", 0, r.result.definersIntroduced);
            // reverse order of elimination
            StringBuilder rev = new StringBuilder();
            for (int i = 99; i >= 1; i--) rev.append(i < 99 ? "," : "").append("A").append(i);
            check("Example 1: same result in reverse order",
                    canon("not A0 or A100", "not A0 or some r.A100"), run(sb.toString(), rev.toString(), opts(0)).clauseStrings());
        }

        // ---------------------------------------------------------------- Section 1: inverse roles
        {
            Proto.Run r = run("C or some r.A\nK or all r.not A", "A", opts(0));
            check("Section 1: {C or some r.A, K or all r.not A} gives C or some r.all r-.K",
                    canon("C or some r.(all r-.K)"), r.clauseStrings());
            check("Section 1: no definer", 0, r.result.definersIntroduced);
        }

        // ---------------------------------------------------------------- Example 2 (normalization)
        {
            TermFactory f = new TermFactory();
            Ontology o = DLParser.parse("B <= some r.(A and all s.A)");
            ClauseSet v = new ClauseSet(f);
            List<Integer> d0 = new ArrayList<>();
            for (Term ax : o.toTerms(f)) { List<Term> cl = new ArrayList<>(); new Clausifier(f).clausify(ax, -1, cl, d0); for (Term c : cl) v.add(c); }
            List<Integer> zs = new Normalizer(f).normalize(v, f.concept("A"), -1);
            List<String> got = new ArrayList<>();
            for (Term c : v.all()) got.add(f.show(c));
            Collections.sort(got);
            check("Example 2: one definer", 1, zs.size());
            check("Example 2: not B or some r.Z, not Z or A, not Z or all s.A",
                    canon("not B or some r._Z1", "not _Z1 or A", "not _Z1 or all s.A"), got);
        }

        // ---------------------------------------------------------------- Section 4: A occurs twice with atomic fillers
        {
            TermFactory f = new TermFactory();
            ClauseSet v = new ClauseSet(f);
            for (Term ax : DLParser.parse("B or some r.A or all s.not A").toTerms(f)) v.add(ax);
            Normalizer n = new Normalizer(f);
            List<Integer> zs = n.normalize(v, f.concept("A"), -1);
            boolean reduced = true;
            for (Term c : v.all()) reduced &= n.isReduced(c, f.concept("A"));
            check("Section 4: B or some r.A or all s.not A needs one definer", 1, zs.size());
            check("Section 4: the result is A-reduced", true, reduced);
        }

        // ---------------------------------------------------------------- Section 4: inverse universal restrictions
        {
            TermFactory f = new TermFactory();
            ClauseSet v = new ClauseSet(f);
            for (Term ax : DLParser.parse("C or all r-.A\nD or all r-.not A").toTerms(f)) v.add(ax);
            new Normalizer(f).normalize(v, f.concept("A"), -1);
            List<String> got = new ArrayList<>();
            for (Term c : v.all()) got.add(f.show(c));
            Collections.sort(got);
            check("Section 4: C or all r-.A becomes A or all r.C; D or all r-.not A becomes not A or all r.D",
                    canon("A or all r.C", "not A or all r.D"), got);
        }

        // ---------------------------------------------------------------- Example 3 (combination rule)
        {
            Proto.Run r = run("B or A\nC or some r.A\nE or not A\nK or all w.not A\nF or some u.not A", "A", opts(0));
            check("Example 3: (R1) B or E, (R2) K or all w.B, (R5) C or some r.(E and all w-.K), (R7) F or some u.B",
                    canon("B or E", "K or all w.B", "C or some r.(E and all w-.K)", "F or some u.B"), r.clauseStrings());
        }

        // ---------------------------------------------------------------- Section 5.1: conjunction in Gamma, purely positive name
        {
            check("Section 5.1: C or some r.A, E1 or not A, E2 or not A gives C or some r.(E1 and E2)",
                    canon("C or some r.(E1 and E2)"),
                    run("C or some r.A\nE1 or not A\nE2 or not A", "A", opts(0)).clauseStrings());
            check("Section 5.1: if A occurs only positively, the rule yields C or some r.top and D or some s-.top",
                    canon("C or some r.top", "D or some s-.top"),
                    run("C or some r.A\nD or some s-.A\nB or A", "A", opts(0)).clauseStrings());
        }

        // ---------------------------------------------------------------- all eight premise forms at once
        {
            Proto.Run r = run("B or A\nC or some r.A\nD or some s-.A\nH or all t.A\n"
                    + "E or not A\nF or some u.not A\nG or some v-.not A\nK or all w.not A", "A", opts(0));
            check("Figure 1: all eight conclusions",
                    canon("B or E", "K or all w.B", "H or all t.E", "K or all w.(all t-.H)",
                            "C or some r.(E and all w-.K)", "D or some s-.(E and all w-.K)",
                            "F or some u.(B and all t-.H)", "G or some v-.(B and all t-.H)"),
                    r.clauseStrings());
            check("Figure 1: this step has premises some R.A and some R.not A together", 1, r.result.mixedSteps);
        }

        // ---------------------------------------------------------------- Blocking (Section 5.2)
        {
            String o = "B or A\nnot A or some r.A";
            Proto.Run r1 = run(o, "A", opts(0));
            check("Blocking: role depth 1, so g = 1", 1, r1.result.g);
            check("Blocking: output {B or some r.some r.Z2, not Z2 or some r.Z2}",
                    canon("B or some r.(some r._Z2)", "not _Z2 or some r._Z2"), r1.clauseStrings());
            check("Blocking: with g = 1, Z2 is stopped by the generation bound", 1, r1.result.blockedByGeneration);
            Proto.Run r5 = run(o, "A", opts(5));
            check("Blocking: with g = 5 the output is the same",
                    canon("B or some r.(some r._Z2)", "not _Z2 or some r._Z2"), r5.clauseStrings());
            check("Blocking: with g = 5, Z2 is stopped by the test Blocked", 1, r5.result.blockedByTest);
            check("Blocking: with g = 5, the generation bound is not used", 0, r5.result.blockedByGeneration);
        }

        // ---------------------------------------------------------------- Completeness and its limits
        {
            String o = "not A or some r.A";
            Proto.Run r = run(o, "A", opts(5));
            check("Limits: {not A or some r.A} blocks at not Z2 or some r.Z2",
                    canon("not _Z2 or some r._Z2"), r.clauseStrings());
            Forgetter.Options p = opts(5); p.purity = true;
            check("Limits: with the purity check the result is the empty ontology",
                    canon(), run(o, "A", p).clauseStrings());

            String cyc = "B or A\nnot A or some r.A or some s.A";
            Proto.Run c8 = run(cyc, "A", opts(3));
            check("Limits: the cycle through two definers is never stopped by the test Blocked", 0, c8.result.blockedByTest);
            check("Limits: it is stopped by the generation bound", true, c8.result.blockedByGeneration > 0);
        }

        // ---------------------------------------------------------------- Comparison with LETHE
        {
            Proto.Run r = run("C or some r.A\nK or all r.not A", "A", opts(0));
            check("Comparison with LETHE: (R5) with Gamma- = all r-.K yields the result directly, without definers",
                    Arrays.asList(canon("C or some r.(all r-.K)"), 0), Arrays.asList(r.clauseStrings(), r.result.definersIntroduced));
        }

        // ---------------------------------------------------------------- Appendix B: a complete run
        {
            String o = "C <= some r.(A and some s.A)\nA <= E\nB <= all r.not A";
            Proto.Run r = run(o, "A", opts(0));
            check("Appendix B: g = role depth = 2", 2, r.result.g);
            check("Appendix B: D0 is empty", 0, r.result.definersFromClausification);
            check("Appendix B: one definer Z1 in all", 1, r.result.definersIntroduced);
            check("Appendix B: Z1 is eliminated, nothing is blocked",
                    Arrays.asList(1, 0, 0), Arrays.asList(r.result.definersEliminated, r.result.blockedByTest, r.result.blockedByGeneration));
            check("Appendix B: result not C or some r.(E and all r-.not B and some s.(E and all r-.not B))",
                    canon("not C or some r.(E and all r-.not B and some s.(E and all r-.not B))"), r.clauseStrings());

            // the intermediate clause set after the for loop
            TermFactory f = new TermFactory();
            ClauseSet v = new ClauseSet(f);
            List<Integer> d0 = new ArrayList<>();
            for (Term ax : DLParser.parse(o).toTerms(f)) { List<Term> cl = new ArrayList<>(); new Clausifier(f).clausify(ax, -1, cl, d0); for (Term c : cl) v.add(c); }
            int a = f.concept("A");
            new Normalizer(f).normalize(v, a, -1);
            List<String> premises = new ArrayList<>();
            for (Term c : v.clausesWith(a)) premises.add(f.show(c));
            Collections.sort(premises);
            check("Appendix B: premises not Z1 or A, not Z1 or some s.A, E or not A, not B or all r.not A",
                    canon("not _Z1 or A", "not _Z1 or some s.A", "E or not A", "not B or all r.not A"), premises);
            Eliminator.Step s = new Eliminator(f).eliminate(v, a);
            check("Appendix B: Gamma- = E and all r-.not B", canon("E and all r-.not B").get(0), f.show(s.gammaMinus));
            check("Appendix B: Gamma+ = not Z1", canon("not _Z1").get(0), f.show(s.gammaPlus));
            List<String> after = new ArrayList<>();
            for (Term c : v.all()) after.add(f.show(c));
            Collections.sort(after);
            check("Appendix B: V after the for loop",
                    canon("not _Z1 or E", "not B or all r.not _Z1", "not _Z1 or some s.(E and all r-.not B)", "not C or some r._Z1"), after);
            int z1 = f.concept("_Z1");
            List<String> def = new ArrayList<>();
            for (Term c : v.definition(z1)) def.add(f.show(c));
            Collections.sort(def);
            check("Appendix B: H(Z1) = {not Z1 or E, not Z1 or some s.(E and all r-.not B)}",
                    canon("not _Z1 or E", "not _Z1 or some s.(E and all r-.not B)"), def);
            check("Appendix B: V is already Z1-reduced", 0, new Normalizer(f).normalize(v, z1, z1).size());
            Eliminator.Step s2 = new Eliminator(f).eliminate(v, z1);
            check("Appendix B: Gamma- for Z1", canon("E and some s.(E and all r-.not B) and all r-.not B").get(0), f.show(s2.gammaMinus));
            check("Appendix B: Gamma+ for Z1 is top", "⊤", f.show(s2.gammaPlus));
            check("Appendix B: (R1) to (R4) produce nothing, (R5) one clause",
                    Arrays.asList(0, 0, 0, 0, 1, 0), Arrays.asList(s2.r1, s2.r2, s2.r3, s2.r4, s2.r56, s2.r78));
        }

        // ---------------------------------------------------------------- Appendix C: nested inputs
        {
            for (int k : new int[]{2, 4, 6}) {
                StringBuilder inner = new StringBuilder("(A and B)"), expect = new StringBuilder("(E and B)");
                for (int i = 1; i < k; i++) { inner = new StringBuilder("(A and some r." + inner + ")"); expect = new StringBuilder("(E and some r." + expect + ")"); }
                String o = "C <= some r." + inner + "\nA <= E";
                for (int g = 1; g <= 6; g++) {
                    Proto.Run r = run(o, "A", opts(g));
                    if (g >= k) check("Appendix C: nested input k = " + k + ", g = " + g + " returns the result of forgetting",
                            canon("not C or some r." + expect), r.clauseStrings());
                    else check("Appendix C: nested input k = " + k + ", g = " + g + " keeps k - g definers", k - g, r.result.definersLeft.size());
                }
                check("Appendix C: nested input k = " + k + " has role depth k", k, DLParser.parse(o).roleDepth());
            }
        }

        // ---------------------------------------------------------------- Appendix C: the cycle through two definers
        {
            String cyc = "B or A\nnot A or some r.A or some s.A";
            int[][] expected = {{6, 4, 5}, {17, 11, 12}, {68, 51, 52}, {452, 384, 385}};
            for (int g = 1; g <= 4; g++) {
                Proto.Run r = run(cyc, "A", opts(g));
                check("Appendix C, Table 5: g = " + g + " (definers created, kept, clauses in the output)",
                        Arrays.toString(expected[g - 1]),
                        Arrays.toString(new int[]{r.result.definersIntroduced, r.result.definersLeft.size(), r.result.clauses.size()}));
                check("Appendix C, Table 5: g = " + g + ", the test Blocked never applies", 0, r.result.blockedByTest);
            }
        }

        // ---------------------------------------------------------------- the role-depth example
        {
            String o = "C <= some r.B\nB <= some s.(A and D)\nA <= E";
            Proto.Run r1 = run(o, "A,B", opts(0));
            check("Role-depth example: role depth 1, g = 1", 1, r1.result.g);
            check("Role-depth example: with g = 1 one definer is kept", 1, r1.result.definersLeft.size());
            check("Role-depth example: with g = 2 the result is C <= some r.some s.(D and E)",
                    canon("not C or some r.(some s.(D and E))"), run(o, "A,B", opts(2)).clauseStrings());
            check("Role-depth example: same with the order B, A and g = 2",
                    canon("not C or some r.(some s.(D and E))"), run(o, "B,A", opts(2)).clauseStrings());
        }

        // ---------------------------------------------------------------- clausification (Section 2)
        {
            TermFactory f = new TermFactory();
            List<Term> out = new ArrayList<>(); List<Integer> fresh = new ArrayList<>();
            Clausifier cl = new Clausifier(f);
            for (Term ax : DLParser.parse("A <= B and (C or D)").toTerms(f)) cl.clausify(ax, -1, out, fresh);
            List<String> got = new ArrayList<>(); for (Term c : out) got.add(f.show(c)); Collections.sort(got);
            check("Section 2: a single literal and a conjunction are split", canon("not A or B", "not A or C or D"), got);
            check("Section 2: no fresh name is needed", 0, fresh.size());

            out.clear(); fresh.clear(); got.clear();
            for (Term ax : DLParser.parse("A <= B or (C and D)").toTerms(f)) cl.clausify(ax, -1, out, fresh);
            for (Term c : out) got.add(f.show(c)); Collections.sort(got);
            check("Section 2: in any other disjunction the conjunction is named",
                    canon("not A or B or _Z1", "not _Z1 or C", "not _Z1 or D"), got);
            check("Section 2: the fresh name is returned in D0", 1, fresh.size());

            out.clear(); fresh.clear(); got.clear();
            for (Term ax : DLParser.parse("A <= B or A\ntop <= top or C\nA and bot <= C").toTerms(f)) cl.clausify(ax, -1, out, fresh);
            check("Section 2: tautological clauses are removed", 0, out.size());
        }

        System.out.println();
        System.out.println(checks + " checks, " + failures + " failures");
        if (failures > 0) { System.out.println("FAILED"); System.exit(1); }
        System.out.println("ALL PASS");
    }

    static TreeSet<String> set(List<String> l) { return new TreeSet<>(l); }
}
