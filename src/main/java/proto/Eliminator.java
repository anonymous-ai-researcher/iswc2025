package proto;

import java.util.ArrayList;
import java.util.List;

/**
 * The combination rule of Figure 1 of the paper. For a clause set in A-reduced form without the
 * literals (forall r^-.A) and (forall r^-.not A), it replaces all A-clauses by the clauses (R1) to (R8).
 *
 * Premises, with the names of the paper:
 *   positive   B or A        C or (exists r.A)       D or (exists s^-.A)       H or (forall t.A)
 *   negative   E or not A    F or (exists u.not A)   G or (exists v^-.not A)   K or (forall w.not A)
 *
 * Gamma^- is the conjunction of all E and all (forall w^-.K);
 * Gamma^+ is the conjunction of all B and all (forall t^-.H).
 *
 * Conclusions:
 *   (R1) B or E                         (R5) C or (exists r.Gamma^-)
 *   (R2) K or (forall w.B)              (R6) D or (exists s^-.Gamma^-)
 *   (R3) H or (forall t.E)              (R7) F or (exists u.Gamma^+)
 *   (R4) K or (forall w.forall t^-.H)   (R8) G or (exists v^-.Gamma^+)
 *
 * The premises C and D differ only in the direction of the role, and so do F and G; they are kept
 * in one list each, with the role (name or inverse) of the restriction.
 */
public final class Eliminator {
    /** A premise: the A-free rest of the clause and, for restrictions, the role. */
    private static final class Premise {
        final Term rest; final int role;
        /** for an existential premise whose filler is P and A (or P and not A): P; otherwise top */
        Term conj;
        Premise(Term rest, int role) { this.rest = rest; this.role = role; }
    }

    /** What one application of the rule did. */
    public static final class Step {
        public int b, cd, h, e, fg, k;                 // numbers of premises of each form
        public int r1, r2, r3, r4, r56, r78;           // numbers of conclusions produced (before duplicates are merged)
        public Term gammaMinus, gammaPlus;
        public final List<Term> conclusions = new ArrayList<>();
        /** premises with A under an existential restriction and premises with (not A) under one are both present */
        public boolean mixed() { return cd > 0 && fg > 0; }
    }

    private final TermFactory f;
    /** the rule is not applied if it would produce more conclusions than this; 0 for no limit */
    public long maxConclusions = 0;
    /** if not null, run from time to time while conclusions are produced; it may throw to stop the run */
    public Runnable guard = null;
    private int ticks = 0;

    private void tick() { if (guard != null && (++ticks & 1023) == 0) guard.run(); }

    public Eliminator(TermFactory f) { this.f = f; }

    public Step eliminate(ClauseSet v, int a) {
        List<Premise> bs = new ArrayList<>(), cs = new ArrayList<>(), hs = new ArrayList<>();
        List<Premise> es = new ArrayList<>(), fs = new ArrayList<>(), ks = new ArrayList<>();
        Term posA = f.pos(a), negA = f.neg(a);
        List<Term> premises = v.clausesWith(a);
        for (Term clause : premises) {
            Term[] ls = f.literals(clause);
            Term lit = null;
            List<Term> others = new ArrayList<>(ls.length);
            for (Term l : ls) {
                if (l.has(a)) {
                    if (lit != null) throw new IllegalStateException("not in reduced form: " + f.show(clause));
                    lit = l;
                } else others.add(l);
            }
            Term rest = f.or(others);
            if (lit == posA) bs.add(new Premise(rest, -1));
            else if (lit == negA) es.add(new Premise(rest, -1));
            else if (lit.kind == Term.EX && lit.kids[0].kind == Term.AND && f.reducedFiller(lit, a)) {
                Term atom = null;
                List<Term> pk = new ArrayList<>();
                for (Term k : lit.kids[0].kids) { if (k.isAtomOf(a)) atom = k; else pk.add(k); }
                Premise p = new Premise(rest, lit.sym);
                p.conj = f.and(pk);
                (atom == posA ? cs : fs).add(p);
            }
            else if (lit.isRestriction() && (lit.kids[0] == posA || lit.kids[0] == negA)) {
                boolean positive = lit.kids[0] == posA;
                if (lit.kind == Term.EX) (positive ? cs : fs).add(new Premise(rest, lit.sym));
                else {
                    if (TermFactory.isInverse(lit.sym))
                        throw new IllegalStateException("inverse universal restriction was not rewritten: " + f.show(clause));
                    (positive ? hs : ks).add(new Premise(rest, lit.sym));
                }
            } else throw new IllegalStateException("not in reduced form: " + f.show(clause));
        }

        Step step = new Step();
        step.b = bs.size(); step.cd = cs.size(); step.h = hs.size();
        step.e = es.size(); step.fg = fs.size(); step.k = ks.size();

        long expected = (long) bs.size() * es.size() + (long) ks.size() * bs.size() + (long) hs.size() * es.size()
                + (long) ks.size() * hs.size() + cs.size() + fs.size();
        if (maxConclusions > 0 && expected > maxConclusions) throw new Forgetter.LimitReached("conclusions of one step");

        List<Term> gm = new ArrayList<>();
        for (Premise e : es) gm.add(e.rest);
        for (Premise k : ks) gm.add(f.all(TermFactory.inverse(k.role), k.rest));
        Term gammaMinus = f.and(gm);
        List<Term> gp = new ArrayList<>();
        for (Premise b : bs) gp.add(b.rest);
        for (Premise h : hs) gp.add(f.all(TermFactory.inverse(h.role), h.rest));
        Term gammaPlus = f.and(gp);
        step.gammaMinus = gammaMinus; step.gammaPlus = gammaPlus;

        List<Term> out = step.conclusions;
        for (Premise b : bs) for (Premise e : es) { out.add(f.or(b.rest, e.rest)); step.r1++; tick(); }                      // (R1)
        for (Premise k : ks) for (Premise b : bs) { out.add(f.or(k.rest, f.all(k.role, b.rest))); step.r2++; tick(); }       // (R2)
        for (Premise h : hs) for (Premise e : es) { out.add(f.or(h.rest, f.all(h.role, e.rest))); step.r3++; tick(); }       // (R3)
        for (Premise k : ks) for (Premise h : hs) {                                                                  // (R4)
            out.add(f.or(k.rest, f.all(k.role, f.all(TermFactory.inverse(h.role), h.rest)))); step.r4++; tick();
        }
        for (Premise c : cs) { out.add(f.or(c.rest, f.ex(c.role, c.conj == null ? gammaMinus : f.and(c.conj, gammaMinus)))); step.r56++; }   // (R5), (R6)
        for (Premise g : fs) { out.add(f.or(g.rest, f.ex(g.role, g.conj == null ? gammaPlus : f.and(g.conj, gammaPlus)))); step.r78++; }     // (R7), (R8)

        for (Term p : premises) v.remove(p);
        for (Term c : out) {
            tick();
            if (c.has(a)) throw new IllegalStateException("conclusion still contains the eliminated name");
            v.add(c);
        }
        if (v.occurs(a)) throw new IllegalStateException("the eliminated name still occurs");
        return step;
    }
}
