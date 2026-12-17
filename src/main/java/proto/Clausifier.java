package proto;

import java.util.ArrayList;
import java.util.List;

/**
 * Conversion into clausal normal form (Section 2 of the paper).
 *
 * For a concept E in negation normal form, read as "top SubClassOf E":
 * top-level conjunctions are split into separate clauses; a disjunction L or (E1 and ... and En) of a
 * single literal L and a conjunction is split into the clauses L or Ei; in every other disjunction the
 * structural transformation replaces each conjunction E outside role restrictions by a fresh concept
 * name W and adds the clauses obtained from (not W) or E in the same way. Tautological clauses are
 * not produced.
 */
public final class Clausifier {
    private final TermFactory f;

    public Clausifier(TermFactory f) { this.f = f; }

    /**
     * @param concept  a concept in negation normal form, read as "top SubClassOf concept"
     * @param parent   the parent of the fresh names (-1 for none); it fixes their generation
     * @param out      receives the clauses
     * @param fresh    receives the fresh names introduced by the structural transformation
     */
    public void clausify(Term concept, int parent, List<Term> out, List<Integer> fresh) {
        if (concept == f.TOP) return;
        if (concept.kind == Term.AND) {
            for (Term k : concept.kids) clausify(k, parent, out, fresh);
            return;
        }
        Term[] members = concept.kind == Term.OR ? concept.kids : new Term[]{concept};
        List<Term> literals = new ArrayList<>(), conjunctions = new ArrayList<>();
        for (Term m : members) (m.kind == Term.AND ? conjunctions : literals).add(m);
        if (conjunctions.isEmpty()) {
            if (!f.isTautology(concept)) out.add(concept);
            return;
        }
        if (literals.size() == 1 && conjunctions.size() == 1) {
            Term l = literals.get(0);
            for (Term e : conjunctions.get(0).kids) clausify(f.or(l, e), parent, out, fresh);
            return;
        }
        // structural transformation
        List<Term> clause = new ArrayList<>(literals);
        List<Term> definitions = new ArrayList<>();
        for (Term e : conjunctions) {
            int w = f.freshDefiner(parent);
            fresh.add(w);
            clause.add(f.pos(w));
            definitions.add(f.or(f.neg(w), e));
        }
        Term c = f.or(clause);
        if (!f.isTautology(c)) out.add(c);
        for (Term d : definitions) clausify(d, parent, out, fresh);
    }
}
