package proto;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** An ALCI ontology: a list of concept inclusions C SubClassOf D, as read from a file. */
public final class Ontology {
    /** each entry is {C, D} */
    public final List<Raw[]> inclusions = new ArrayList<>();
    /** logical axioms of the source file (0 for the text format, where it equals the number of lines read) */
    public int logicalAxioms = 0;
    /** axioms of the source that are outside ALCI and were dropped, by reason */
    public final Map<String, Integer> dropped = new TreeMap<>();
    /** exact rewrites applied while reading (for instance, at-least-1 restrictions into existential ones) */
    public int rewrites = 0;
    public String iri = "http://example.org/ontology";

    /**
     * The definitions of the source, each as {C, D}: "the concept names of C are defined in terms of the
     * concept names of D". One entry for every SubClassOf axiom C SubClassOf D; for an equivalence
     * A == D with a concept name A, the single entry {A, D} (not the converse inclusion, which would make
     * every definition circular); for an equivalence between two complex concepts, both directions.
     * Used only by {@link #hasCyclicDefinitions()}.
     */
    public final List<Raw[]> definitions = new ArrayList<>();

    public void add(Raw c, Raw d) { inclusions.add(new Raw[]{c, d}); definitions.add(new Raw[]{c, d}); }

    /** Adds the two inclusions of an equivalence C == D. */
    public void addEquivalence(Raw c, Raw d) {
        inclusions.add(new Raw[]{c, d}); inclusions.add(new Raw[]{d, c});
        if (c.op == Raw.Op.NAME) definitions.add(new Raw[]{c, d});
        else if (d.op == Raw.Op.NAME) definitions.add(new Raw[]{d, c});
        else { definitions.add(new Raw[]{c, d}); definitions.add(new Raw[]{d, c}); }
    }

    /**
     * Cyclic concept definitions: some concept name is defined directly or indirectly in terms of itself.
     * The graph has an edge from A to B if some definition {C, D} has A in C and B in D (see
     * {@link #definitions}); the ontology is cyclic if this graph has a cycle. For instance,
     * {A SubClassOf exists r.B, B SubClassOf A} is cyclic, and {A == exists r.B, B SubClassOf C} is not.
     */
    public boolean hasCyclicDefinitions() {
        java.util.Map<String, Integer> id = new java.util.HashMap<>();
        java.util.List<Set<Integer>> out = new ArrayList<>();
        for (Raw[] d : definitions) {
            Set<String> l = new LinkedHashSet<>(), r = new LinkedHashSet<>(), roles = new LinkedHashSet<>();
            d[0].collect(l, roles); d[1].collect(r, roles);
            for (String a : l) for (String b : r) {
                for (String x : new String[]{a, b}) if (!id.containsKey(x)) { id.put(x, out.size()); out.add(new java.util.HashSet<>()); }
                if (a.equals(b)) return true;
                out.get(id.get(a)).add(id.get(b));
            }
        }
        // a cycle exists iff a depth-first search finds a back edge (iterative)
        int n = out.size();
        byte[] state = new byte[n];
        for (int s = 0; s < n; s++) {
            if (state[s] != 0) continue;
            java.util.ArrayDeque<int[]> stack = new java.util.ArrayDeque<>();
            java.util.ArrayDeque<java.util.Iterator<Integer>> its = new java.util.ArrayDeque<>();
            state[s] = 1; stack.push(new int[]{s}); its.push(out.get(s).iterator());
            while (!stack.isEmpty()) {
                java.util.Iterator<Integer> it = its.peek();
                if (it.hasNext()) {
                    int v = it.next();
                    if (state[v] == 1) return true;
                    if (state[v] == 0) { state[v] = 1; stack.push(new int[]{v}); its.push(out.get(v).iterator()); }
                } else { state[stack.pop()[0]] = 2; its.pop(); }
            }
        }
        return false;
    }

    public void drop(String reason) { dropped.merge(reason, 1, Integer::sum); }

    public int droppedTotal() { int n = 0; for (int v : dropped.values()) n += v; return n; }

    /** role depth of the ontology: the maximal nesting depth of role restrictions in a concept inclusion */
    public int roleDepth() {
        int d = 0;
        for (Raw[] ci : inclusions) d = Math.max(d, Math.max(ci[0].roleDepth(), ci[1].roleDepth()));
        return d;
    }

    public long size() {
        long s = 0;
        for (Raw[] ci : inclusions) s += ci[0].size() + ci[1].size() + 1;
        return s;
    }

    public boolean usesInverse() {
        for (Raw[] ci : inclusions) if (ci[0].usesInverse() || ci[1].usesInverse()) return true;
        return false;
    }

    public boolean hasRestriction() {
        for (Raw[] ci : inclusions) if (ci[0].hasRestriction() || ci[1].hasRestriction()) return true;
        return false;
    }

    public Set<String> conceptNames() {
        Set<String> c = new LinkedHashSet<>(), r = new LinkedHashSet<>();
        for (Raw[] ci : inclusions) { ci[0].collect(c, r); ci[1].collect(c, r); }
        return c;
    }

    public Set<String> roleNames() {
        Set<String> c = new LinkedHashSet<>(), r = new LinkedHashSet<>();
        for (Raw[] ci : inclusions) { ci[0].collect(c, r); ci[1].collect(c, r); }
        return r;
    }

    /** The negation normal form of the concept, or of its negation. */
    public static Term nnf(TermFactory f, Raw c, boolean positive) {
        switch (c.op) {
            case TOP: return positive ? f.TOP : f.BOT;
            case BOT: return positive ? f.BOT : f.TOP;
            case NAME: return f.lit(f.concept(c.name), positive);
            case NOT: return nnf(f, c.kids.get(0), !positive);
            case SOME: case ALL: {
                int role = TermFactory.roleCode(f.role(c.name), c.inverse);
                Term filler = nnf(f, c.kids.get(0), positive);
                boolean existential = (c.op == Raw.Op.SOME) == positive;
                return existential ? f.ex(role, filler) : f.all(role, filler);
            }
            default: {
                List<Term> ks = new ArrayList<>(c.kids.size());
                for (Raw k : c.kids) ks.add(nnf(f, k, positive));
                boolean conjunction = (c.op == Raw.Op.AND) == positive;
                return conjunction ? f.and(ks) : f.or(ks);
            }
        }
    }

    /** One concept per inclusion C SubClassOf D: the negation normal form of (not C) or D. */
    public List<Term> toTerms(TermFactory f) {
        // register the names in the order of the file, so that runs are reproducible
        for (String c : conceptNames()) f.concept(c);
        for (String r : roleNames()) f.role(r);
        List<Term> out = new ArrayList<>(inclusions.size());
        for (Raw[] ci : inclusions) out.add(f.or(nnf(f, ci[0], false), nnf(f, ci[1], true)));
        return out;
    }
}
