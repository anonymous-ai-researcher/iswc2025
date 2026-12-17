package proto;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Normalization into A-reduced form (Section 4 of the paper).
 *
 * Normalization rule. Let L1 or ... or Ln be an A-clause with a literal Li = Q R.S, Q a quantifier,
 * R a role and A in sig(S), such that S is neither A nor (not A), or A also occurs in some Lj with
 * j different from i. Replace S in Li by a fresh definer Z and add the clauses obtained by converting
 * (not Z) or S into clausal form. The rule is applied exhaustively.
 *
 * Rewriting inverse universal restrictions. C or (forall r^-.A) becomes A or (forall r.C), and
 * C or (forall r^-.not A) becomes (not A) or (forall r.C).
 */
public final class Normalizer {
    private final TermFactory f;
    private final Clausifier clausifier;

    /**
     * An extension that is not part of the paper; off by default. With it, a clause C or (forall R.Y) in
     * which x occurs only in Y, where Y is neither x, (not x) nor a conjunction, is rewritten into
     * Y or (forall R^-.C) before the normalization rule is tried. The two clauses are equivalent (this is
     * the equivalence that the paper uses for forall r^-.A, applied to any role and any filler), and no
     * definer is introduced for Y.
     */
    public boolean surface = false;

    /** if not null, run from time to time; it may throw to stop the run */
    public Runnable guard = null;
    private int ticks = 0;

    public Normalizer(TermFactory f) { this.f = f; this.clausifier = new Clausifier(f); }

    /** Is the clause in x-reduced form (Definition 4)? Clauses without x are. */
    public boolean isReduced(Term clause, int x) {
        if (!clause.has(x)) return true;
        Term found = null;
        for (Term l : f.literals(clause)) {
            if (!l.has(x)) continue;
            if (found != null) return false;       // x occurs in two literals
            found = l;
        }
        if (found.isAtomOf(x)) return true;
        return found.isRestriction() && f.reducedFiller(found, x);
    }

    /**
     * Chooses the literal to which the normalization rule is applied next. The paper allows any
     * order; this order introduces the fewest definers for the clause and is deterministic.
     * 1. A restriction whose filler contains x and is neither x nor (not x) has to be replaced in any
     *    case (first side condition), so these come first, in the order of the literals.
     * 2. Afterwards every literal with x is x, (not x), or a restriction with filler x or (not x), and
     *    the clause is reduced if there is only one of them. Otherwise (second side condition) exactly
     *    one may stay: the literal x or (not x) if the clause has one, and else the first restriction.
     */
    /** the universal restriction to surface, or null: x occurs in no other literal, and the filler is no conjunction */
    private Term surfaceable(Term[] ls, int x) {
        Term found = null;
        for (Term l : ls) {
            if (!l.has(x)) continue;
            if (found != null) return null;
            found = l;
        }
        if (found == null || found.kind != Term.ALL) return null;
        Term filler = found.kids[0];
        if (filler.isAtomOf(x) || filler.kind == Term.AND) return null;
        return found;
    }

    private Term choose(Term[] ls, int x) {
        for (Term l : ls) if (l.isRestriction() && l.has(x) && !f.reducedFiller(l, x)) return l;
        boolean atom = false;
        for (Term l : ls) if (l.isAtomOf(x)) atom = true;
        boolean first = true;
        for (Term l : ls) {
            if (!l.isRestriction() || !l.has(x)) continue;
            if (atom || !first) return l;
            first = false;
        }
        throw new IllegalStateException("no literal qualifies for normalization in " + f.show(f.or(ls)));
    }

    /**
     * Brings the clause set into x-reduced form and rewrites inverse universal restrictions on x.
     *
     * @param parent the parent of the definers introduced here: x itself if x is a definer, otherwise -1
     * @return the definers introduced, in the order of their introduction
     */
    public List<Integer> normalize(ClauseSet v, int x, int parent) {
        List<Integer> introduced = new ArrayList<>();
        ArrayDeque<Term> work = new ArrayDeque<>(v.clausesWith(x));
        while (!work.isEmpty()) {
            Term original = work.poll();
            if (guard != null && (++ticks & 255) == 0) guard.run();
            if (!v.contains(original)) continue;
            Term current = original;
            boolean surfaced = false;
            while (!isReduced(current, x)) {
                if (surface) {
                    Term u = surfaceable(f.literals(current), x);
                    if (u != null) {
                        List<Term> rest = new ArrayList<>();
                        for (Term l : f.literals(current)) if (l != u) rest.add(l);
                        Term rewritten = f.or(u.kids[0], f.all(TermFactory.inverse(u.sym), f.or(rest)));
                        List<Term> cls = new ArrayList<>();
                        clausifier.clausify(rewritten, parent, cls, introduced);
                        v.remove(original);
                        for (Term c : cls) if (v.add(c) && c.has(x)) work.add(c);
                        surfaced = true;
                        break;
                    }
                }
                Term chosen = choose(f.literals(current), x);
                Term[] ls = f.literals(current);
                int z = f.freshDefiner(parent);
                introduced.add(z);
                Term filler = chosen.kids[0];
                Term replaced = chosen.kind == Term.EX ? f.ex(chosen.sym, f.pos(z)) : f.all(chosen.sym, f.pos(z));
                List<Term> rest = new ArrayList<>(ls.length);
                for (Term l : ls) if (l != chosen) rest.add(l);
                rest.add(replaced);
                current = f.or(rest);
                // the clauses of (not Z) or S
                List<Term> defs = new ArrayList<>();
                clausifier.clausify(f.or(f.neg(z), filler), parent, defs, introduced);
                for (Term d : defs) if (v.add(d) && d.has(x)) work.add(d);
            }
            if (!surfaced && current != original) { v.remove(original); v.add(current); }
        }
        // rewriting of inverse universal restrictions
        for (Term c : v.clausesWith(x)) {
            Term[] ls = f.literals(c);
            Term target = null;
            for (Term l : ls) if (l.has(x)) target = l;
            if (target.kind == Term.ALL && TermFactory.isInverse(target.sym)) {
                List<Term> rest = new ArrayList<>(ls.length);
                for (Term l : ls) if (l != target) rest.add(l);
                Term rewritten = f.or(target.kids[0], f.all(TermFactory.inverse(target.sym), f.or(rest)));
                v.remove(c);
                v.add(rewritten);
            }
        }
        return introduced;
    }
}
