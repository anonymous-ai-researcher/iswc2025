package proto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A set of clauses with an index from concept names to the clauses in which they occur.
 * Adding a clause applies the clause-level part of Simplify: tautological clauses are not added,
 * and a clause that is already present is not added again. With {@link TermFactory#extended}, a clause
 * is also not added if its literals include all literals of a clause of the set, and adding a clause
 * removes the clauses whose literals include all of its literals.
 */
public final class ClauseSet {
    private final TermFactory f;
    private final LinkedHashSet<Term> clauses = new LinkedHashSet<>();
    private final Map<Integer, LinkedHashSet<Term>> index = new HashMap<>();
    private long symbols = 0;
    /** every literal to the clauses that contain it (only with extended simplification) */
    private final Map<Term, LinkedHashSet<Term>> byLiteral = new HashMap<>();
    /**
     * a literal to the clauses filed under it; every clause is filed under one of its literals, the one
     * that occurred in the fewest clauses when the clause was added (only with extended simplification)
     */
    private final Map<Term, LinkedHashSet<Term>> byFirst = new HashMap<>();
    private final Map<Term, Term> filedUnder = new HashMap<>();
    /** the number of clauses deleted or rejected because another clause subsumes them */
    public long subsumed = 0;

    public ClauseSet(TermFactory f) { this.f = f; }

    /** @return true if the clause was added */
    public boolean add(Term clause) {
        if (!f.isClause(clause)) throw new IllegalStateException("not a clause: " + f.show(clause));
        if (f.isTautology(clause)) return false;
        if (clauses.contains(clause)) return false;
        Term[] ls = f.literals(clause);
        if (f.extended) {
            if (clause == f.BOT) {
                for (Term d : new ArrayList<>(clauses)) { remove(d); subsumed++; }
            } else {
                if (clauses.contains(f.BOT)) { subsumed++; return false; }
                // is the clause subsumed? A subsuming clause is filed under one of its literals.
                for (Term l : ls) {
                    LinkedHashSet<Term> cs = byFirst.get(l);
                    if (cs == null) continue;
                    for (Term c : cs) if (subset(f.literals(c), ls)) { subsumed++; return false; }
                }
                // the clauses it subsumes contain its rarest literal
                LinkedHashSet<Term> rare = null;
                for (Term l : ls) {
                    LinkedHashSet<Term> cs = byLiteral.get(l);
                    if (cs == null) { rare = null; break; }
                    if (rare == null || cs.size() < rare.size()) rare = cs;
                }
                if (rare != null) {
                    List<Term> gone = null;
                    for (Term d : rare) {
                        Term[] ds = f.literals(d);
                        if (ds.length > ls.length && subset(ls, ds)) { if (gone == null) gone = new ArrayList<>(); gone.add(d); }
                    }
                    if (gone != null) for (Term d : gone) { remove(d); subsumed++; }
                }
            }
        }
        clauses.add(clause);
        symbols = Math.min(Term.MAX_SIZE, symbols + clause.size);
        for (int n : clause.names) index.computeIfAbsent(n, k -> new LinkedHashSet<>()).add(clause);
        if (f.extended && ls.length > 0) {
            Term key = ls[0];
            int fewest = Integer.MAX_VALUE;
            for (Term l : ls) {
                LinkedHashSet<Term> cs = byLiteral.get(l);
                int n = cs == null ? 0 : cs.size();
                if (n < fewest) { fewest = n; key = l; }
            }
            for (Term l : ls) byLiteral.computeIfAbsent(l, k -> new LinkedHashSet<>()).add(clause);
            byFirst.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(clause);
            filedUnder.put(clause, key);
        }
        return true;
    }

    /** are all members of a among the members of b? Both are sorted by id and free of repetitions. */
    private static boolean subset(Term[] a, Term[] b) {
        if (a.length > b.length) return false;
        int j = 0;
        for (Term x : a) {
            while (j < b.length && b[j].id < x.id) j++;
            if (j == b.length || b[j] != x) return false;
            j++;
        }
        return true;
    }

    /** Adds an arbitrary concept as an axiom "top SubClassOf concept" (for writing an input ontology only). */
    void add0(Term axiom) {
        if (axiom == f.TOP || !clauses.add(axiom)) return;
        symbols += axiom.size;
        for (int x : axiom.names) index.computeIfAbsent(x, k -> new LinkedHashSet<>()).add(axiom);
    }

    public void remove(Term clause) {
        if (!clauses.remove(clause)) return;
        symbols -= clause.size;
        for (int n : clause.names) {
            LinkedHashSet<Term> s = index.get(n);
            s.remove(clause);
            if (s.isEmpty()) index.remove(n);
        }
        Term[] ls = f.literals(clause);
        if (f.isClause(clause) && ls.length > 0 && !byLiteral.isEmpty()) {
            for (Term l : ls) {
                LinkedHashSet<Term> s = byLiteral.get(l);
                if (s != null) { s.remove(clause); if (s.isEmpty()) byLiteral.remove(l); }
            }
            Term key = filedUnder.remove(clause);
            LinkedHashSet<Term> s = key == null ? null : byFirst.get(key);
            if (s != null) { s.remove(clause); if (s.isEmpty()) byFirst.remove(key); }
        }
    }

    public boolean contains(Term clause) { return clauses.contains(clause); }
    public int size() { return clauses.size(); }
    public Set<Term> all() { return Collections.unmodifiableSet(clauses); }

    /** Does the concept name occur in some clause? */
    public boolean occurs(int name) { return index.containsKey(name); }

    /** The clauses in which the concept name occurs (a copy, in insertion order). */
    public List<Term> clausesWith(int name) {
        LinkedHashSet<Term> s = index.get(name);
        return s == null ? new ArrayList<>() : new ArrayList<>(s);
    }

    /** The concept names that occur in some clause. */
    public Set<Integer> names() { return Collections.unmodifiableSet(index.keySet()); }

    /** Def(V, Z): the clauses that contain the literal "not Z" outside the scope of any role restriction. */
    public LinkedHashSet<Term> definition(int z) {
        LinkedHashSet<Term> out = new LinkedHashSet<>();
        LinkedHashSet<Term> s = index.get(z);
        if (s == null) return out;
        Term nz = f.neg(z);
        for (Term c : s) for (Term l : f.literals(c)) if (l == nz) { out.add(c); break; }
        return out;
    }

    /** the number of symbols of all clauses together */
    public long symbolCount() { return symbols; }
}
