package proto;

import java.io.PrintStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Algorithm 1 of the paper: forgetting concept names with blocking.
 *
 * <pre>
 *  1  (V, D0) := Clausify(O);  V := Simplify(V)
 *  2  D := D0;  H := empty
 *  3  for each concept name A in F
 *  4      (V, Dnew) := Normalize(V, A)                      -- no parent
 *  5      D := D + Dnew
 *  6      V := Simplify(Eliminate(V, A))                    -- combination rule
 *  8  while D is not empty
 *  9      choose Z in D;  D := D - {Z}
 * 10      if Z does not occur in V then continue
 * 11      if gen(Z) > g or Blocked(V, Z, H) then continue   -- blocking: Z stays in V
 * 14      H(Z) := Def(V, Z)
 * 15      (V, Dnew) := Normalize(V, Z)                      -- parent Z
 * 16      D := D + Dnew
 * 17      V := Simplify(Eliminate(V, Z))
 * 19  return V
 * </pre>
 *
 * Simplify is carried out by the term constructors and by {@link ClauseSet#add}.
 * Choices that the paper leaves open, and how they are fixed here:
 * the names of F are eliminated in the order in which they are given, and line 9 takes the
 * definers in the order of their introduction (first in, first out) unless {@link Options#lifo} is set.
 */
public final class Forgetter {

    private long roundLimit = 0, firstRoundSymbols = 0;

    public static final class Options {
        /** generation bound g; a value below 1 means "the role depth of the input, or 1 if it has no role restriction" */
        public int generationBound = 0;
        /**
         * An extension that is not part of the paper, off (0) by default. If positive, definers that line 11
         * blocked only because of the generation bound are taken up again with a doubled bound, round after
         * round, until none is left or the bound would exceed this value. If a round reaches the deadline or
         * the size limit, the result of the previous round is returned instead of an error. Every round's
         * result is Sigma-inseparable from the input (Theorem 1 holds for every g).
         */
        public int adaptiveMax = 0;
        /** with adaptiveMax: a later round is stopped, and the previous result returned, once the clause set has
         *  more than this many times the symbols it had after the first round (at least 2000 are assumed); 0 = no such limit */
        public double adaptiveGrowth = 0;
        /** an extension that is not part of the paper, see {@link TermFactory#conjunctFillers}; off by default */
        public boolean conjunctFillers = false;
        /** for diagnosis only: skip the second test of line 11 (Blocked), so that only g stops the unfolding */
        public boolean noBlockTest = false;
        /** line 9 takes the most recently introduced definer first */
        public boolean lifo = false;
        /** the purity check of Section 5.2 before a name is normalized; not part of Algorithm 1, off by default */
        public boolean purity = false;
        /** an extension that is not part of the paper, see {@link Normalizer#surface}; off by default */
        public boolean surface = false;
        /** if true, only the Simplify rules of the paper are applied, see {@link TermFactory#extended} */
        public boolean paperSimplify = !TermFactory.DEFAULT_EXTENDED;
        /** if not null, every step is written here */
        public PrintStream trace = null;
        /** System.nanoTime() value after which the run stops with {@link Timeout}; 0 for none */
        public long deadline = 0;
        /** the run stops with {@link LimitReached} when the clause set has more symbols than this; 0 for no limit */
        public long maxSymbols = 0;
        /** the run stops with {@link LimitReached} when one elimination step would produce more clauses than this; 0 for no limit */
        public long maxConclusions = 0;
        /** if not null, told about the progress of the run */
        public Listener listener = null;
        /** if not null and set to true by another thread, the run stops with {@link Cancelled} */
        public java.util.concurrent.atomic.AtomicBoolean cancel = null;
    }

    /** Receives the progress of a run; called on the thread of the run. */
    public interface Listener {
        /**
         * @param phase   0 clausification done, 1 eliminating the names of F, 2 eliminating definers, 3 done
         * @param done    names or definers handled so far in this phase
         * @param total   names of F, or definers handled plus definers waiting
         * @param current the name being eliminated, or null
         */
        void progress(int phase, int done, int total, String current);
    }

    /** The run was cancelled through {@link Options#cancel}. */
    public static final class Cancelled extends RuntimeException {
        public Cancelled() { super("cancelled"); }
    }

    /** A resource bound of {@link Options} was reached. Not part of the algorithm. */
    public static final class LimitReached extends RuntimeException {
        public LimitReached(String what) { super("limit reached: " + what); }
    }

    public static final class Timeout extends RuntimeException {
        public Timeout() { super("time limit reached"); }
    }

    public static final class Result {
        public ClauseSet clauses;
        public int g;
        public int inputRoleDepth;
        public int clausesAfterClausification;
        public long symbolsAfterClausification;
        /** names of F that occurred in the clauses when their turn came */
        public int namesEliminated;
        /** fresh names of the structural transformation in line 1 */
        public int definersFromClausification;
        /** all definers introduced, including those of line 1 */
        public int definersIntroduced;
        public int definersEliminated;
        /** definers skipped in line 10 because they no longer occurred */
        public int definersVanished;
        public int blockedByTest;
        public int blockedByGeneration;
        public int maxGenerationIntroduced;
        public int maxGenerationEliminated;
        /** elimination steps (of names of F and of definers) with premises of both kinds
         *  C or (exists R.X) and F or (exists R.not X), where a substitution in the style of
         *  Ackermann's lemma is not possible */
        public int mixedSteps;
        public int eliminationSteps;
        public int purityReplacements;
        /** rounds of the adaptive generation bound that were completed */
        public int adaptiveRounds;
        /** why the adaptive bound stopped early ("timeout" or "limit"), or null */
        public String adaptiveStopped;
        /** the generation bound of the first round */
        public int gInitial;
        /** definers left after the first round, that is, with the bound gInitial */
        public int definersLeftInitial;
        /** System.nanoTime() when the returned clause set was complete (the end of the last round kept) */
        public long resultReadyAt;
        /** definers that occur in the output, by name */
        public final Set<String> definersLeft = new TreeSet<>();
        public boolean definerFree() { return definersLeft.isEmpty(); }
    }

    private final TermFactory f;
    private final Options opt;
    private final Normalizer normalizer;
    private final Eliminator eliminator;
    private final Clausifier clausifier;

    public Forgetter(TermFactory f, Options opt) {
        this.f = f; this.opt = opt;
        this.normalizer = new Normalizer(f);
        this.normalizer.guard = this::checkTime;
        this.normalizer.surface = opt.surface;
        f.extended = !opt.paperSimplify;
        f.conjunctFillers = opt.conjunctFillers;
        this.eliminator = new Eliminator(f);
        this.eliminator.maxConclusions = opt.maxConclusions;
        this.eliminator.guard = this::checkTime;
        this.clausifier = new Clausifier(f);
    }

    /**
     * @param axioms         one concept per concept inclusion C SubClassOf D: the negation normal form of (not C) or D
     * @param inputRoleDepth the role depth of the input ontology
     * @param forget         the concept names to forget, in the order in which they are eliminated
     */
    public Result forget(List<Term> axioms, int inputRoleDepth, List<Integer> forget) {
        Result res = new Result();
        res.inputRoleDepth = inputRoleDepth;
        res.g = opt.generationBound >= 1 ? opt.generationBound : Math.max(1, inputRoleDepth);

        // line 1
        ClauseSet v = new ClauseSet(f);
        ArrayDeque<Integer> d = new ArrayDeque<>();
        List<Integer> d0 = new ArrayList<>();
        for (Term ax : axioms) {
            List<Term> cls = new ArrayList<>();
            clausifier.clausify(ax, -1, cls, d0);
            for (Term c : cls) v.add(c);
        }
        res.clauses = v;
        res.clausesAfterClausification = v.size();
        res.symbolsAfterClausification = v.symbolCount();
        res.definersFromClausification = d0.size();
        res.definersIntroduced = d0.size();
        // line 2
        d.addAll(d0);
        for (int z : d0) res.maxGenerationIntroduced = Math.max(res.maxGenerationIntroduced, f.gen(z));
        java.util.HashMap<Integer, LinkedHashSet<Term>> h = new java.util.HashMap<>();
        trace("Line 1. Clausify and Simplify: %d clauses, D0 = %s", v.size(), names(d0));
        traceClauses(v);

        // lines 3 to 7
        tell(0, 0, forget.size(), null);
        int handled = 0;
        for (int a : forget) {
            checkTime();
            tell(1, handled++, forget.size(), f.conceptName(a));
            if (!v.occurs(a)) { trace("%s does not occur; nothing to do", f.conceptName(a)); continue; }
            res.namesEliminated++;
            step(v, a, -1, d, res);
        }

        // lines 8 to 18
        List<Integer> genBlocked = new ArrayList<>();
        drain(v, d, h, res, genBlocked);
        res.gInitial = res.g;
        firstRoundSymbols = v.symbolCount();
        res.resultReadyAt = System.nanoTime();
        for (int n : v.names()) if (f.isDefiner(n)) res.definersLeftInitial++;

        // the adaptive generation bound (an extension, off by default)
        while (opt.adaptiveMax > 0 && res.g < opt.adaptiveMax) {
            List<Integer> again = new ArrayList<>();
            for (int z : genBlocked) if (v.occurs(z)) again.add(z);
            if (again.isEmpty()) break;
            List<Term> snapshot = new ArrayList<>(v.all());
            int previous = res.g;
            res.g = (int) Math.min(opt.adaptiveMax, Math.max(previous + 1L, 2L * previous));
            trace("Adaptive bound: %d definers were blocked by g = %d; g is now %d", again.size(), previous, res.g);
            genBlocked.clear();
            d.addAll(again);
            roundLimit = opt.adaptiveGrowth > 0 ? (long) (opt.adaptiveGrowth * Math.max(2000L, firstRoundSymbols)) : 0;
            try {
                drain(v, d, h, res, genBlocked);
                res.adaptiveRounds++;
                res.resultReadyAt = System.nanoTime();
            } catch (Timeout | LimitReached e) {
                res.adaptiveStopped = e instanceof Timeout ? "timeout" : "limit";
                trace("Adaptive bound: the round with g = %d stopped (%s); the result for g = %d is returned", res.g, res.adaptiveStopped, previous);
                v = new ClauseSet(f);
                for (Term c : snapshot) v.add0(c);
                res.clauses = v;
                res.g = previous;
                d.clear();
                break;
            }
        }

        for (int n : v.names()) if (f.isDefiner(n)) res.definersLeft.add(f.conceptName(n));
        tell(3, 1, 1, null);
        trace("Output: %d clauses, definers left: %s", v.size(), res.definersLeft);
        traceClauses(v);
        return res;
    }

    /** Normalize and Eliminate for the name x (lines 4 to 6 and 15 to 17). */
    private void step(ClauseSet v, int x, int parent, ArrayDeque<Integer> d, Result res) {
        String nx = f.conceptName(x);
        if (opt.purity) {
            Boolean value = pureValue(v, x);
            if (value != null) {
                for (Term c : v.clausesWith(x)) { v.remove(c); v.add(f.assign(c, x, value)); }
                res.purityReplacements++;
                trace("Purity: %s is replaced by %s", nx, value ? "⊤" : "⊥");
                return;
            }
        }
        List<Integer> fresh = normalizer.normalize(v, x, parent);
        checkSize(v);
        d.addAll(fresh);
        res.definersIntroduced += fresh.size();
        for (int z : fresh) res.maxGenerationIntroduced = Math.max(res.maxGenerationIntroduced, f.gen(z));
        if (opt.trace != null) {
            trace("Normalize(V, %s): new definers %s%s", nx, names(fresh),
                    fresh.isEmpty() ? "" : " (generation " + f.gen(fresh.get(0)) + ", parent "
                            + (parent < 0 ? "none" : f.conceptName(parent)) + ")");
            for (Term c : v.clausesWith(x)) trace("    premise  %s", f.show(c));
        }
        checkSize(v);
        Eliminator.Step s = eliminator.eliminate(v, x);
        checkSize(v);
        res.eliminationSteps++;
        if (s.mixed()) res.mixedSteps++;
        if (opt.trace != null) {
            trace("Eliminate(V, %s): Γ⁻ = %s, Γ⁺ = %s", nx, f.show(s.gammaMinus), f.show(s.gammaPlus));
            trace("    conclusions: R1 %d, R2 %d, R3 %d, R4 %d, R5/R6 %d, R7/R8 %d", s.r1, s.r2, s.r3, s.r4, s.r56, s.r78);
            for (Term c : new LinkedHashSet<>(s.conclusions))
                trace("    %s%s", f.show(c), f.isTautology(c) ? "   (tautological, removed)" : "");
        }
    }

    /**
     * Blocked(V, Z, H): Def(V, Z) is not empty and equals H(Z') with Z' replaced by Z, for some ancestor Z' of Z.
     * @return the ancestor, or -1
     */
    private int blockedBy(Set<Term> def, int z, java.util.Map<Integer, LinkedHashSet<Term>> h) {
        if (def.isEmpty()) return -1;
        for (int anc = f.parentOf(z); anc >= 0; anc = f.parentOf(anc)) {
            LinkedHashSet<Term> old = h.get(anc);
            if (old == null || old.size() != def.size()) continue;
            boolean same = true;
            for (Term c : old) if (!def.contains(f.rename(c, anc, z))) { same = false; break; }
            if (same) return anc;
        }
        return -1;
    }

    /**
     * The purity check of Section 5.2. If every clause in which x occurs positively also contains
     * (not x) outside the scope of any role restriction, x can be replaced by bot; dually by top.
     * @return FALSE for bot, TRUE for top, null if neither applies
     */
    private Boolean pureValue(ClauseSet v, int x) {
        Term px = f.pos(x), nx = f.neg(x);
        boolean bot = true, top = true;
        for (Term c : v.clausesWith(x)) {
            boolean hasPos = occurs(c, x, true), hasNeg = occurs(c, x, false);
            boolean topPos = false, topNeg = false;
            for (Term l : f.literals(c)) { if (l == px) topPos = true; if (l == nx) topNeg = true; }
            if (hasPos && !topNeg) bot = false;
            if (hasNeg && !topPos) top = false;
        }
        return bot ? Boolean.FALSE : top ? Boolean.TRUE : null;
    }

    private boolean occurs(Term t, int x, boolean positive) {
        if (!t.has(x)) return false;
        if (t.kind == Term.POS) return positive;
        if (t.kind == Term.NEG) return !positive;
        for (Term k : t.kids) if (occurs(k, x, positive)) return true;
        return false;
    }

    /** lines 8 to 18 of Algorithm 1 */
    private void drain(ClauseSet v, ArrayDeque<Integer> d, java.util.HashMap<Integer, LinkedHashSet<Term>> h, Result res, List<Integer> genBlocked) {
        int handled = 0;
        while (!d.isEmpty()) {
            checkTime();
            int z = opt.lifo ? d.pollLast() : d.pollFirst();                    // line 9
            tell(2, handled, handled + d.size() + 1, f.conceptName(z));
            handled++;
            if (!v.occurs(z)) {                                                 // line 10
                res.definersVanished++;
                trace("%s no longer occurs", f.conceptName(z));
                continue;
            }
            LinkedHashSet<Term> def = v.definition(z);
            if (f.gen(z) > res.g) {                                             // line 11, first test
                res.blockedByGeneration++;
                genBlocked.add(z);
                trace("%s is blocked: generation %d exceeds g = %d", f.conceptName(z), f.gen(z), res.g);
                continue;
            }
            int ancestor = opt.noBlockTest ? -1 : blockedBy(def, z, h);         // line 11, second test
            if (ancestor >= 0) {
                res.blockedByTest++;
                trace("%s is blocked: Def(V, %s) repeats the definition of its ancestor %s",
                        f.conceptName(z), f.conceptName(z), f.conceptName(ancestor));
                continue;
            }
            h.put(z, def);                                                      // line 14
            trace("H(%s) = %s", f.conceptName(z), showSet(def));
            res.definersEliminated++;
            res.maxGenerationEliminated = Math.max(res.maxGenerationEliminated, f.gen(z));
            step(v, z, z, d, res);                                              // lines 15 to 17
        }

    }

    private void checkTime() {
        if (opt.cancel != null && opt.cancel.get()) throw new Cancelled();
        if (opt.deadline != 0 && System.nanoTime() > opt.deadline) throw new Timeout();
    }

    private void tell(int phase, int done, int total, String current) {
        if (opt.listener != null) opt.listener.progress(phase, done, total, current);
    }

    private void checkSize(ClauseSet v) {
        if (opt.maxSymbols > 0 && v.symbolCount() > opt.maxSymbols) throw new LimitReached("symbols");
        if (roundLimit > 0 && v.symbolCount() > roundLimit) throw new LimitReached("growth");
    }

    // ---------------------------------------------------------------- trace

    private void trace(String format, Object... args) {
        if (opt.trace != null) opt.trace.println(String.format(format, args));
    }

    private void traceClauses(ClauseSet v) {
        if (opt.trace == null) return;
        for (String s : sorted(v.all())) opt.trace.println("    " + s);
    }

    private List<String> names(List<Integer> ids) {
        List<String> out = new ArrayList<>();
        for (int i : ids) out.add(f.conceptName(i));
        return out;
    }

    private String showSet(Set<Term> s) { return "{" + String.join(", ", sorted(s)) + "}"; }

    public List<String> sorted(Iterable<Term> clauses) {
        List<String> out = new ArrayList<>();
        for (Term c : clauses) out.add(f.show(c));
        java.util.Collections.sort(out);
        return out;
    }
}
