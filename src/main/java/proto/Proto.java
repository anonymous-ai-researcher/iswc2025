package proto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Programmatic entry point: forget concept names from an ontology. */
public final class Proto {
    public static final class Run {
        public TermFactory factory;
        public Forgetter.Result result;
        /** names of the forgetting signature that are not concept names of the ontology */
        public List<String> unknown = new ArrayList<>();
        /** the clauses of the output in the notation of the paper, sorted */
        public List<String> clauseStrings() {
            List<String> out = new ArrayList<>();
            for (Term c : result.clauses.all()) out.add(factory.show(c));
            Collections.sort(out);
            return out;
        }
    }

    private Proto() { }

    /**
     * Runs Algorithm 1.
     * @param forget the concept names to forget, eliminated in this order
     */
    public static Run forget(Ontology o, List<String> forget, Forgetter.Options opt) {
        Run run = new Run();
        TermFactory f = new TermFactory();
        run.factory = f;
        List<Term> axioms = o.toTerms(f);
        java.util.LinkedHashSet<Integer> idSet = new java.util.LinkedHashSet<>();
        for (String n : forget) {
            Integer id = f.conceptIdOrNull(n);
            if (id == null) run.unknown.add(n); else idSet.add(id);
        }
        List<Integer> ids = new ArrayList<>(idSet);
        run.result = new Forgetter(f, opt).forget(axioms, o.roleDepth(), ids);
        for (int id : ids)
            if (run.result.clauses.occurs(id)) throw new IllegalStateException("a forgotten name occurs in the output");
        return run;
    }
}
