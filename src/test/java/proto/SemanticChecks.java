package proto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Checks the implementation against the semantics of ALCI on finite interpretations, independently
 * of the code that it tests. Run: java proto.SemanticChecks [seed] [rounds]
 *
 * S1  Clausify:   the clauses and the input have the same models up to the fresh names.
 * S2  Normalize:  the same for the definers that normalization introduces (Lemma 1).
 * S3  Eliminate, soundness: every model of the premises satisfies the conclusions (Lemma 3).
 * S4  Eliminate, completeness: for every model I of the conclusions, the interpretation with two
 *     copies (d,0), (d,1) of every element d, where (d,0) is in A iff d is in Gamma^- and (d,1) is in
 *     A iff d is not in Gamma^+, is a model of the premises. This is the construction in the proof of
 *     Lemma 3; the two interpretations are bisimilar over all other names.
 * S5  Algorithm 1, soundness: every model of the input, with the definers that the output still
 *     contains interpreted suitably, is a model of the output; checked for definer-free outputs.
 * M*  Deliberately wrong variants of the rule. Each of them must be refuted by S3 or S4; this shows
 *     that the checks can fail.
 *
 * The program ends with ALL PASS or exits with status 1.
 */
public final class SemanticChecks {

    /** a finite interpretation with at most 6 elements; sets of elements are bit masks */
    static final class Interp {
        final int n, full;
        final int[] ext;        // concept name -> set
        final int[][] succ;     // role name -> element -> set of successors
        Interp(int n, int concepts, int roles) {
            this.n = n; this.full = (1 << n) - 1; this.ext = new int[concepts]; this.succ = new int[roles][n];
        }
        int successors(int roleCode, int d) {
            int r = roleCode >> 1;
            if ((roleCode & 1) == 0) return succ[r][d];
            int m = 0;
            for (int e = 0; e < n; e++) if ((succ[r][e] >> d & 1) == 1) m |= 1 << e;
            return m;
        }
        int eval(Term t) {
            switch (t.kind) {
                case Term.TOP: return full;
                case Term.BOT: return 0;
                case Term.POS: return t.sym < ext.length ? ext[t.sym] : 0;
                case Term.NEG: return full & ~(t.sym < ext.length ? ext[t.sym] : 0);
                case Term.AND: { int m = full; for (Term k : t.kids) m &= eval(k); return m; }
                case Term.OR: { int m = 0; for (Term k : t.kids) m |= eval(k); return m; }
                default: {
                    int c = eval(t.kids[0]), m = 0;
                    for (int d = 0; d < n; d++) {
                        int s = successors(t.sym, d);
                        boolean in = t.kind == Term.EX ? (s & c) != 0 : (s & ~c) == 0;
                        if (in) m |= 1 << d;
                    }
                    return m;
                }
            }
        }
        boolean models(Iterable<Term> clauses) {
            for (Term c : clauses) if (eval(c) != full) return false;
            return true;
        }
    }

    static Random rnd;
    static int failures = 0;

    static Interp randomInterp(int concepts, int roles) {
        int n = 1 + rnd.nextInt(3);
        Interp i = new Interp(n, concepts, roles);
        for (int c = 0; c < concepts; c++) i.ext[c] = rnd.nextInt(1 << n);
        int density = rnd.nextInt(4);
        for (int r = 0; r < roles; r++) for (int d = 0; d < n; d++) {
            int m = rnd.nextInt(1 << n);
            if (density == 0) m &= rnd.nextInt(1 << n);
            if (density == 3) m |= rnd.nextInt(1 << n);
            i.succ[r][d] = m;
        }
        return i;
    }

    /** can the names in {@code fresh} be interpreted so that all clauses hold? (exhaustive) */
    static boolean expandable(Interp i, Iterable<Term> clauses, List<Integer> fresh) {
        int bits = fresh.size() * i.n;
        if (bits > 18) throw new IllegalStateException("too many fresh names for an exhaustive check");
        int[] saved = i.ext.clone();
        try {
            for (int code = 0; code < (1 << bits); code++) {
                for (int k = 0; k < fresh.size(); k++) i.ext[fresh.get(k)] = (code >> (k * i.n)) & i.full;
                if (i.models(clauses)) return true;
            }
            return false;
        } finally { System.arraycopy(saved, 0, i.ext, 0, saved.length); }
    }

    // ---------------------------------------------------------------- random syntax

    static final String[] NAMES = {"A", "B", "C", "D"};
    static final String[] ROLES = {"r", "s"};

    static Raw randomConcept(int depth, int names) {
        int k = rnd.nextInt(depth <= 0 ? 3 : 10);
        switch (k) {
            case 0: case 1: return Raw.name(NAMES[rnd.nextInt(names)]);
            case 2: return rnd.nextInt(6) == 0 ? (rnd.nextBoolean() ? Raw.TOP : Raw.BOT) : Raw.not(Raw.name(NAMES[rnd.nextInt(names)]));
            case 3: return Raw.not(randomConcept(depth - 1, names));
            case 4: case 5: return Raw.and(randomConcept(depth - 1, names), randomConcept(depth - 1, names));
            case 6: return Raw.or(randomConcept(depth - 1, names), randomConcept(depth - 1, names));
            case 7: case 8: return Raw.some(ROLES[rnd.nextInt(2)], rnd.nextInt(3) == 0, randomConcept(depth - 1, names));
            default: return Raw.all(ROLES[rnd.nextInt(2)], rnd.nextInt(3) == 0, randomConcept(depth - 1, names));
        }
    }

    static Ontology randomOntology(int names) {
        Ontology o = new Ontology();
        int n = 1 + rnd.nextInt(4);
        for (int i = 0; i < n; i++) o.add(randomConcept(1 + rnd.nextInt(2), names), randomConcept(1 + rnd.nextInt(3), names));
        return o;
    }

    static void fail(String check, String detail) {
        failures++;
        if (failures <= 20) System.out.println("FAIL  " + check + ": " + detail);
    }

    static TermFactory newFactory() {
        TermFactory f = new TermFactory();
        f.extended = tautMode;
        f.conjunctFillers = conjMode;
        for (String n : NAMES) f.concept(n);
        for (String r : ROLES) f.role(r);
        return f;
    }

    static List<String> show(TermFactory f, Iterable<Term> ts) {
        List<String> out = new ArrayList<>();
        for (Term t : ts) out.add(f.show(t));
        return out;
    }

    // ---------------------------------------------------------------- S1, S2, S5

    static long s1 = 0, s2 = 0, s5 = 0, s5runs = 0, limited = 0;
    /** the extension of Normalizer.surface is checked on every second input */
    static boolean surfaceMode = false;
    /** extended simplification (TermFactory.extended) is checked on two of every four inputs */
    static boolean tautMode = false;
    /** the adaptive generation bound is checked on four of every eight inputs */
    static boolean adaptiveMode = false;
    /** the purity check is applied on every third input */
    static boolean purityMode = false;
    /** conjunctive existential fillers in reduced form (TermFactory.conjunctFillers) on three of every five inputs */
    static boolean conjMode = false;

    static void clausifyNormalizeForget(int interps) {
        TermFactory f = newFactory();
        Ontology o = randomOntology(4);
        List<Term> axioms = o.toTerms(f);
        ClauseSet v = new ClauseSet(f);
        List<Integer> d0 = new ArrayList<>();
        Clausifier cl = new Clausifier(f);
        for (Term ax : axioms) { List<Term> cs = new ArrayList<>(); cl.clausify(ax, -1, cs, d0); for (Term c : cs) v.add(c); }
        List<Term> before = new ArrayList<>(v.all());
        // S1
        if (d0.size() <= 3) for (int k = 0; k < interps; k++) {
            Interp i = randomInterp(f.conceptCount(), 2);
            boolean left = i.models(axioms), right = expandable(i, before, d0);
            s1++;
            if (left != right) fail("S1 Clausify", show(f, axioms) + " vs " + show(f, before));
        }
        // S2
        int a = f.concept("A");
        Normalizer nzr = new Normalizer(f);
        nzr.surface = surfaceMode;
        List<Integer> zs = nzr.normalize(v, a, -1);
        List<Term> after = new ArrayList<>(v.all());
        Normalizer nz = new Normalizer(f);
        for (Term c : after) if (!nz.isReduced(c, a)) fail("S2 Normalize", "not reduced: " + f.show(c));
        for (Term c : after) for (Term l : f.literals(c))
            if (l.kind == Term.ALL && TermFactory.isInverse(l.sym) && l.kids[0].isAtomOf(a)) fail("S2 Normalize", "inverse universal restriction left: " + f.show(c));
        if (zs.size() <= 3 && d0.size() <= 3) for (int k = 0; k < interps; k++) {
            Interp i = randomInterp(f.conceptCount(), 2);
            boolean left = i.models(before), right = expandable(i, after, zs);
            s2++;
            if (left != right) fail("S2 Normalize", show(f, before) + " vs " + show(f, after));
        }
        // S5
        TermFactory g = newFactory();
        Forgetter.Options opt = new Forgetter.Options();
        opt.generationBound = 3;
        opt.surface = surfaceMode; opt.paperSimplify = !tautMode; opt.adaptiveMax = adaptiveMode ? 64 : 0; opt.purity = purityMode; opt.conjunctFillers = conjMode;
        opt.deadline = System.nanoTime() + 2_000_000_000L;
        opt.maxSymbols = 200000; opt.maxConclusions = 200000;
        List<Integer> forget = new ArrayList<>(Arrays.asList(g.concept("A")));
        if (rnd.nextBoolean()) forget.add(g.concept("B"));
        List<Term> in = o.toTerms(g);
        Forgetter.Result res;
        try { res = new Forgetter(g, opt).forget(in, o.roleDepth(), forget); } catch (Forgetter.Timeout | Forgetter.LimitReached t) { limited++; return; }
        for (int x : forget) if (res.clauses.occurs(x)) fail("S5 Algorithm 1", "forgotten name in the output");
        if (!res.definerFree()) return;
        s5runs++;
        for (int k = 0; k < interps; k++) {
            Interp i = randomInterp(4, 2);
            if (!i.models(in)) continue;
            s5++;
            if (!i.models(res.clauses.all())) fail("S5 Algorithm 1", show(g, in) + " does not entail " + show(g, res.clauses.all()));
        }
    }

    // ---------------------------------------------------------------- S3, S4 and the wrong variants

    static long s3 = 0, s4 = 0;
    static final String[] MUTANTS = {"M1 without (R1)", "M2 without (R2)", "M3 without (R3)", "M4 without (R4)",
            "M5 without (R5),(R6)", "M6 without (R7),(R8)", "M7 Gamma- taken apart in (R5),(R6)", "M8 (R2) with the inverse role"};
    static final long[] refuted = new long[MUTANTS.length];

    static Term randomRest(TermFactory f) {
        List<Term> ls = new ArrayList<>();
        int n = rnd.nextInt(3);
        for (int i = 0; i < n; i++) {
            Term atom = f.lit(1 + rnd.nextInt(3), rnd.nextBoolean());
            int k = rnd.nextInt(5);
            int role = TermFactory.roleCode(rnd.nextInt(2), rnd.nextInt(3) == 0);
            ls.add(k == 0 ? f.ex(role, atom) : k == 1 ? f.all(role, atom) : atom);
        }
        return f.or(ls);
    }

    static void rule(int interps) {
        TermFactory f = newFactory();
        int a = f.concept("A");
        ClauseSet v = new ClauseSet(f);
        Term pa = f.pos(a), na = f.neg(a);
        // premises of the eight forms; the role of a universal premise is a role name
        for (int form = 0; form < 8; form++) {
            int count = rnd.nextInt(3) == 0 ? 0 : 1 + rnd.nextInt(2);
            for (int i = 0; i < count; i++) {
                Term rest = randomRest(f);
                int name = rnd.nextInt(2);
                Term lit;
                switch (form) {
                    case 0: lit = pa; break;
                    case 1: lit = f.ex(TermFactory.roleCode(name, false), pa); break;
                    case 2: lit = f.ex(TermFactory.roleCode(name, true), pa); break;
                    case 3: lit = f.all(TermFactory.roleCode(name, false), pa); break;
                    case 4: lit = na; break;
                    case 5: lit = f.ex(TermFactory.roleCode(name, false), na); break;
                    case 6: lit = f.ex(TermFactory.roleCode(name, true), na); break;
                    default: lit = f.all(TermFactory.roleCode(name, false), na);
                }
                // with conjunctive fillers, an existential filler A (or not A) becomes P and A (or P and not A)
                if (f.conjunctFillers && lit.kind == Term.EX && rnd.nextBoolean()) {
                    Term p = randomRest(f);
                    Term filler = f.and(p, lit.kids[0]);
                    if (filler.kind == Term.AND) lit = f.ex(lit.sym, filler);
                }
                v.add(f.or(rest, lit));
            }
        }
        if (rnd.nextBoolean()) v.add(randomRest(f));
        List<Term> premises = new ArrayList<>(v.all());
        Eliminator.Step step = new Eliminator(f).eliminate(v, a);
        List<Term> conclusions = new ArrayList<>(v.all());

        // the wrong variants
        List<List<Term>> mutants = new ArrayList<>();
        int[] bounds = {0, step.r1, step.r1 + step.r2, step.r1 + step.r2 + step.r3, step.r1 + step.r2 + step.r3 + step.r4,
                step.r1 + step.r2 + step.r3 + step.r4 + step.r56, step.conclusions.size()};
        List<Term> others = new ArrayList<>();
        for (Term p : premises) if (!p.has(a)) others.add(p);
        for (int m = 0; m < 6; m++) {
            List<Term> mut = new ArrayList<>(others);
            for (int i = 0; i < step.conclusions.size(); i++) if (i < bounds[m] || i >= bounds[m + 1]) mut.add(step.conclusions.get(i));
            mutants.add(mut);
        }
        {   // M7: C or exists r.E for every conjunct E of Gamma- separately
            List<Term> mut = new ArrayList<>(others);
            for (int i = 0; i < step.conclusions.size(); i++) if (i < bounds[4] || i >= bounds[5]) mut.add(step.conclusions.get(i));
            Term[] conj = step.gammaMinus.kind == Term.AND ? step.gammaMinus.kids : new Term[]{step.gammaMinus};
            for (Term p : premises) for (Term l : f.literals(p)) if (l.kind == Term.EX && l.kids[0] == pa) {
                List<Term> rest = new ArrayList<>();
                for (Term x : f.literals(p)) if (x != l) rest.add(x);
                for (Term e : conj) { List<Term> c = new ArrayList<>(rest); c.add(f.ex(l.sym, e)); mut.add(f.or(c)); }
            }
            mutants.add(mut);
        }
        {   // M8: K or forall w^-.B in place of K or forall w.B
            List<Term> mut = new ArrayList<>(others);
            for (int i = 0; i < step.conclusions.size(); i++) {
                Term c = step.conclusions.get(i);
                if (i >= bounds[1] && i < bounds[2]) {
                    List<Term> ls = new ArrayList<>();
                    boolean done = false;
                    for (Term l : f.literals(c)) {
                        if (!done && l.kind == Term.ALL) { ls.add(f.all(TermFactory.inverse(l.sym), l.kids[0])); done = true; } else ls.add(l);
                    }
                    c = f.or(ls);
                }
                mut.add(c);
            }
            mutants.add(mut);
        }

        for (int k = 0; k < interps; k++) {
            Interp i = randomInterp(f.conceptCount(), 2);
            // S3: soundness
            boolean modelOfPremises = i.models(premises);
            if (modelOfPremises) {
                s3++;
                if (!i.models(conclusions)) fail("S3 soundness", show(f, premises) + " does not entail " + show(f, conclusions));
                for (int m = 0; m < mutants.size(); m++) if (!i.models(mutants.get(m))) refuted[m]++;
            }
            // S4: completeness by the two-copy construction; the interpretation of A in i is irrelevant
            Interp j = twoCopies(i, a, i.eval(step.gammaMinus), i.eval(step.gammaPlus));
            if (i.models(conclusions)) {
                s4++;
                if (!j.models(premises)) fail("S4 completeness", show(f, conclusions) + " has a model whose two-copy interpretation violates " + show(f, premises));
            }
            for (int m = 0; m < mutants.size(); m++) if (i.models(mutants.get(m)) && !j.models(premises)) refuted[m]++;
        }
    }

    /** elements (d,0) = d and (d,1) = d + n; A holds at (d,0) iff d is in gammaMinus, at (d,1) iff d is not in gammaPlus */
    static Interp twoCopies(Interp i, int a, int gammaMinus, int gammaPlus) {
        int n = i.n;
        Interp j = new Interp(2 * n, i.ext.length, i.succ.length);
        for (int c = 0; c < i.ext.length; c++) j.ext[c] = i.ext[c] | (i.ext[c] << n);
        for (int r = 0; r < i.succ.length; r++) for (int d = 0; d < n; d++) {
            int both = i.succ[r][d] | (i.succ[r][d] << n);
            j.succ[r][d] = both; j.succ[r][d + n] = both;
        }
        j.ext[a] = (gammaMinus & i.full) | ((i.full & ~gammaPlus) << n);
        return j;
    }

    public static void main(String[] args) {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 2026;
        int rounds = args.length > 1 ? Integer.parseInt(args[1]) : 3000;
        rnd = new Random(seed);
        for (int i = 0; i < rounds; i++) { rule(300); surfaceMode = (i % 2 == 1); tautMode = (i % 4 >= 2); adaptiveMode = (i % 8 >= 4); purityMode = (i % 3 == 2); conjMode = (i % 5 >= 2); clausifyNormalizeForget(120); }
        System.out.println("seed " + seed + ", " + rounds + " random inputs per check");
        System.out.println("S1 Clausify: " + s1 + " interpretations compared");
        System.out.println("S2 Normalize: " + s2 + " interpretations compared");
        System.out.println("S3 Eliminate, soundness: " + s3 + " models of the premises");
        System.out.println("S4 Eliminate, completeness: " + s4 + " models of the conclusions");
        System.out.println("S5 Algorithm 1, soundness: " + s5 + " models of the input, " + s5runs + " definer-free runs, " + limited + " runs stopped by a resource bound");
        for (int m = 0; m < MUTANTS.length; m++) {
            System.out.println(MUTANTS[m] + ": refuted " + refuted[m] + " times");
            if (refuted[m] == 0) { failures++; System.out.println("FAIL  the wrong variant " + MUTANTS[m] + " was not refuted"); }
        }
        if (s3 == 0 || s4 == 0 || s5 == 0 || s1 == 0 || s2 == 0) { failures++; System.out.println("FAIL  a check never applied"); }
        System.out.println(failures + " failures");
        if (failures > 0) { System.out.println("FAILED"); System.exit(1); }
        System.out.println("ALL PASS");
    }
}
