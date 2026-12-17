package proto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Creates terms and holds the symbol tables. The constructors apply the simplifications that the
 * paper lists for Simplify and no others: nested conjunctions and disjunctions are flattened,
 * repeated members are removed, C and bot is bot, C and top is C, C or bot is C, C or top is top,
 * (exists R.bot) is bot and (forall R.top) is top. Tautological clauses (a clause with top, or with
 * B and not B among its literals) are removed where clauses are added to a clause set.
 */
public final class TermFactory {
    private static final class Key {
        final Term t;
        Key(Term t) { this.t = t; }
        @Override public int hashCode() { return t.shapeHash(); }
        @Override public boolean equals(Object o) { return o instanceof Key && t.sameShape(((Key) o).t); }
    }

    private final Map<Key, Term> pool = new HashMap<>();
    private int nextId = 0;
    public final Term TOP, BOT;

    // concept names
    private final List<String> conceptNames = new ArrayList<>();
    private final Map<String, Integer> conceptIds = new HashMap<>();
    // definers: generation (0 for ordinary names) and parent (-1 if none)
    private final List<Integer> generation = new ArrayList<>();
    private final List<Integer> parent = new ArrayList<>();
    private int definerCount = 0;
    // role names
    private final List<String> roleNames = new ArrayList<>();
    private final Map<String, Integer> roleIds = new HashMap<>();

    /** prefix of the names of definers; a name that occurs in the input never gets it */
    public static final String DEFINER_PREFIX = "_Z";

    public TermFactory() {
        TOP = intern(Term.TOP, -1, null);
        BOT = intern(Term.BOT, -1, null);
    }

    private Term intern(byte kind, int sym, Term[] kids) {
        Term probe = new Term(nextId, kind, sym, kids);
        Key k = new Key(probe);
        Term old = pool.get(k);
        if (old != null) return old;
        nextId++;
        pool.put(k, probe);
        return probe;
    }

    // ---------------------------------------------------------------- symbols

    public int concept(String name) {
        Integer i = conceptIds.get(name);
        if (i != null) return i;
        int id = conceptNames.size();
        conceptNames.add(name); conceptIds.put(name, id); generation.add(0); parent.add(-1);
        return id;
    }

    public boolean knowsConcept(String name) { return conceptIds.containsKey(name); }
    public Integer conceptIdOrNull(String name) { return conceptIds.get(name); }
    public String conceptName(int id) { return conceptNames.get(id); }
    public int conceptCount() { return conceptNames.size(); }

    public int role(String name) {
        Integer i = roleIds.get(name);
        if (i != null) return i;
        int id = roleNames.size();
        roleNames.add(name); roleIds.put(name, id);
        return id;
    }

    public String roleName(int roleCode) { return roleNames.get(roleCode >> 1); }
    public static boolean isInverse(int roleCode) { return (roleCode & 1) == 1; }
    public static int inverse(int roleCode) { return roleCode ^ 1; }
    public static int roleCode(int roleId, boolean inverse) { return 2 * roleId + (inverse ? 1 : 0); }
    public int roleCount() { return roleNames.size(); }

    /** A fresh definer with the given parent (-1 for none). Its generation is gen(parent) + 1, or 1. */
    public int freshDefiner(int parentDefiner) {
        String name;
        do { name = DEFINER_PREFIX + (++definerCount); } while (conceptIds.containsKey(name));
        int id = concept(name);
        generation.set(id, parentDefiner < 0 ? 1 : generation.get(parentDefiner) + 1);
        parent.set(id, parentDefiner);
        return id;
    }

    public boolean isDefiner(int concept) { return generation.get(concept) > 0; }
    public int gen(int definer) { return generation.get(definer); }
    public int parentOf(int definer) { return parent.get(definer); }

    // ---------------------------------------------------------------- constructors

    public Term pos(int name) { return intern(Term.POS, name, null); }
    public Term neg(int name) { return intern(Term.NEG, name, null); }
    public Term lit(int name, boolean positive) { return positive ? pos(name) : neg(name); }

    public Term ex(int roleCode, Term filler) {
        if (filler == BOT) return BOT;
        return intern(Term.EX, roleCode, new Term[]{filler});
    }

    public Term all(int roleCode, Term filler) {
        if (filler == TOP) return TOP;
        return intern(Term.ALL, roleCode, new Term[]{filler});
    }

    public Term and(Term... ts) { return nary(Term.AND, Arrays.asList(ts)); }
    public Term and(Collection<Term> ts) { return nary(Term.AND, ts); }
    public Term or(Term... ts) { return nary(Term.OR, Arrays.asList(ts)); }
    public Term or(Collection<Term> ts) { return nary(Term.OR, ts); }

    private Term nary(byte kind, Collection<Term> ts) {
        Term unit = kind == Term.AND ? TOP : BOT;       // dropped
        Term zero = kind == Term.AND ? BOT : TOP;       // absorbing
        ArrayList<Term> flat = new ArrayList<>();
        for (Term t : ts) {
            if (t == zero) return zero;
            if (t == unit) continue;
            if (t.kind == kind) flat.addAll(Arrays.asList(t.kids)); else flat.add(t);
        }
        if (flat.isEmpty()) return unit;
        Term[] a = flat.toArray(new Term[0]);
        Arrays.sort(a, (x, y) -> Integer.compare(x.id, y.id));
        int n = 1;
        for (int i = 1; i < a.length; i++) if (a[i] != a[n - 1]) a[n++] = a[i];
        if (n == 1) return a[0];
        // B together with not B: a disjunction is top, a conjunction is bottom (at every nesting depth)
        for (int i = 0; i < n; i++) {
            if (a[i].kind != Term.POS) continue;
            for (int j = 0; j < n; j++) if (a[j].kind == Term.NEG && a[j].sym == a[i].sym) return zero;
        }
        if (extended) {
            // a role restriction together with its complement
            for (int i = 0; i < n; i++) {
                if (a[i].kind != Term.ALL) continue;
                Term c = negate(a[i]);
                for (int j = 0; j < n; j++) if (a[j] == c) return zero;
            }
        }
        return intern(kind, -1, n == a.length ? a : Arrays.copyOf(a, n));
    }

    /** The negation normal form of the negation of a term. */
    public Term negate(Term t) {
        Term n = t.negation;
        if (n == null) { n = negate0(t); t.negation = n; if (n.negation == null) n.negation = t; }
        return n;
    }

    private Term negate0(Term t) {
        switch (t.kind) {
            case Term.TOP: return BOT;
            case Term.BOT: return TOP;
            case Term.POS: return neg(t.sym);
            case Term.NEG: return pos(t.sym);
            case Term.EX: return all(t.sym, negate(t.kids[0]));
            case Term.ALL: return ex(t.sym, negate(t.kids[0]));
            default: {
                ArrayList<Term> ks = new ArrayList<>(t.kids.length);
                for (Term k : t.kids) ks.add(negate(k));
                return t.kind == Term.AND ? or(ks) : and(ks);
            }
        }
    }

    /** Replaces every occurrence of the concept name {@code from} by the concept name {@code to}. */
    public Term rename(Term t, int from, int to) {
        return rename(t, from, to, new IdentityHashMap<>());
    }

    private Term rename(Term t, int from, int to, IdentityHashMap<Term, Term> memo) {
        if (!t.has(from)) return t;
        Term r = memo.get(t);
        if (r != null) return r;
        switch (t.kind) {
            case Term.POS: r = pos(to); break;
            case Term.NEG: r = neg(to); break;
            case Term.EX: r = ex(t.sym, rename(t.kids[0], from, to, memo)); break;
            case Term.ALL: r = all(t.sym, rename(t.kids[0], from, to, memo)); break;
            default: {
                ArrayList<Term> ks = new ArrayList<>(t.kids.length);
                for (Term k : t.kids) ks.add(rename(k, from, to, memo));
                r = t.kind == Term.AND ? and(ks) : or(ks);
            }
        }
        memo.put(t, r);
        return r;
    }

    /** Replaces the concept name by top (value true) or by bot (value false). */
    public Term assign(Term t, int name, boolean value) {
        if (!t.has(name)) return t;
        switch (t.kind) {
            case Term.POS: return value ? TOP : BOT;
            case Term.NEG: return value ? BOT : TOP;
            case Term.EX: return ex(t.sym, assign(t.kids[0], name, value));
            case Term.ALL: return all(t.sym, assign(t.kids[0], name, value));
            default: {
                ArrayList<Term> ks = new ArrayList<>(t.kids.length);
                for (Term k : t.kids) ks.add(assign(k, name, value));
                return t.kind == Term.AND ? and(ks) : or(ks);
            }
        }
    }

    // ---------------------------------------------------------------- clauses

    private static final Term[] NONE = new Term[0];

    /** The literals of a clause. */
    public Term[] literals(Term clause) {
        if (clause == BOT) return NONE;
        if (clause.kind == Term.OR) return clause.kids;
        return new Term[]{clause};
    }

    /** the value of {@link #extended} in factories created from now on (the tests of the paper's examples set it to false) */
    public static boolean DEFAULT_EXTENDED = true;

    /**
     * Extended simplification, on by default. It goes beyond the Simplify of the paper, and uses no reasoner:
     * a disjunction that contains a role restriction and its complement, such as (forall r.B) or (exists r.not B),
     * is top, and a conjunction that contains both is bottom, at every nesting depth; {@link ClauseSet} deletes
     * clauses whose literals include all literals of another clause. If false, only the rules of the paper apply.
     */
    public boolean extended = DEFAULT_EXTENDED;

    /**
     * An extension that is not part of the paper, off by default. With it, an existential restriction whose
     * filler is a conjunction P and A, or P and (not A), with P free of A, counts as reduced for A, and the
     * combination rule replaces A in it by Gamma^- (or not A by Gamma^+), keeping P: C or exists r.(P and A)
     * becomes C or exists r.(P and Gamma^-). See {@link #reducedFiller}.
     */
    public boolean conjunctFillers = false;

    /**
     * Is t (the filler of a restriction lit) acceptable in reduced form for x: x or (not x); with
     * {@link #conjunctFillers}, also, under an existential restriction, a conjunction with exactly one member
     * x or (not x) and no other member that contains x.
     */
    public boolean reducedFiller(Term lit, int x) {
        Term t = lit.kids[0];
        if (t.isAtomOf(x)) return true;
        if (!conjunctFillers || lit.kind != Term.EX || t.kind != Term.AND) return false;
        int atoms = 0;
        for (Term k : t.kids) {
            if (k.isAtomOf(x)) atoms++;
            else if (k.has(x)) return false;
        }
        return atoms == 1;
    }

    /** A clause is tautological if it contains top, or B and not B for some concept name B. */
    public boolean isTautology(Term clause) {
        if (clause == TOP) return true;
        if (clause.kind != Term.OR) return false;
        Term[] ls = clause.kids;
        for (Term l : ls) {
            if (l.kind == Term.POS) {
                Term n = pool.get(new Key(new Term(-1, Term.NEG, l.sym, null)));
                if (n != null) for (Term m : ls) if (m == n) return true;
            }
        }
        return false;
    }

    /** Is the term a clause, that is, a disjunction of literals? */
    public boolean isClause(Term t) {
        if (t.kind == Term.AND) return false;
        if (t.kind == Term.OR) for (Term k : t.kids) if (k.kind == Term.AND) return false;
        return true;
    }

    // ---------------------------------------------------------------- printing

    /** if not null, applied to concept and role names when terms are printed (for instance, to shorten IRIs) */
    public java.util.function.Function<String, String> labeler = null;

    private String label(String name) { return labeler == null ? name : labeler.apply(name); }

    public String show(Term t) {
        StringBuilder sb = new StringBuilder();
        show(t, sb, false);
        return sb.toString();
    }

    private String roleString(int code) { return label(roleName(code)) + (isInverse(code) ? "⁻" : ""); }

    private void show(Term t, StringBuilder sb, boolean nested) {
        switch (t.kind) {
            case Term.TOP: sb.append('⊤'); break;
            case Term.BOT: sb.append('⊥'); break;
            case Term.POS: sb.append(label(conceptName(t.sym))); break;
            case Term.NEG: sb.append('¬').append(label(conceptName(t.sym))); break;
            case Term.EX: case Term.ALL:
                sb.append(t.kind == Term.EX ? '∃' : '∀').append(roleString(t.sym)).append('.');
                show(t.kids[0], sb, true); break;
            default: {
                // members are printed in the order of their own text, so that the output does not
                // depend on the order in which terms were created
                String[] parts = new String[t.kids.length];
                for (int i = 0; i < parts.length; i++) {
                    StringBuilder p = new StringBuilder(); show(t.kids[i], p, true); parts[i] = p.toString();
                }
                Arrays.sort(parts);
                String op = t.kind == Term.AND ? " ⊓ " : " ⊔ ";
                if (nested) sb.append('(');
                for (int i = 0; i < parts.length; i++) { if (i > 0) sb.append(op); sb.append(parts[i]); }
                if (nested) sb.append(')');
            }
        }
    }
}
