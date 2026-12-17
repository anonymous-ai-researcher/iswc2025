package proto;

import java.util.Arrays;

/**
 * An ALCI concept in negation normal form. Terms are created only by {@link TermFactory}, which
 * shares structurally equal terms, so two terms are equal exactly if they are the same object.
 *
 * A clause "top SubClassOf L1 or ... or Ln" is represented by the disjunction of its literals:
 * an OR term whose members are literals, a single literal, or BOT for the empty clause.
 */
public final class Term {
    public static final byte TOP = 0, BOT = 1, POS = 2, NEG = 3, AND = 4, OR = 5, EX = 6, ALL = 7;

    /** sizes are capped here; subterms are shared, so the written size of a term can exceed any memory */
    public static final long MAX_SIZE = Long.MAX_VALUE / 4;
    private static final Term[] NO_KIDS = new Term[0];
    private static final int[] NO_NAMES = new int[0];

    /** creation number; the members of AND and OR are kept sorted by it */
    public final int id;
    public final byte kind;
    /** POS, NEG: the concept name. EX, ALL: the role code (2 * role name + 1 if inverse). Otherwise -1. */
    public final int sym;
    /** AND, OR: the members (at least two, sorted by id, pairwise distinct). EX, ALL: the filler. */
    public final Term[] kids;
    /** the concept names that occur in the term, sorted, without repetitions */
    public final int[] names;
    /** maximal nesting depth of role restrictions */
    public final int depth;
    /** number of symbols needed to write the term */
    public final long size;
    private final int hash;
    /** the negation normal form of the negation, once computed by the factory */
    Term negation;

    Term(int id, byte kind, int sym, Term[] kids) {
        this.id = id;
        this.kind = kind;
        this.sym = sym;
        this.kids = kids == null ? NO_KIDS : kids;
        int h = 31 * kind + sym;
        for (Term k : this.kids) h = 31 * h + k.id;
        this.hash = h;
        switch (kind) {
            case POS:
                names = new int[]{sym}; depth = 0; size = 1; break;
            case NEG:
                names = new int[]{sym}; depth = 0; size = 2; break;
            case EX: case ALL:
                names = this.kids[0].names; depth = this.kids[0].depth + 1; size = Math.min(MAX_SIZE, this.kids[0].size + 2); break;
            case AND: case OR: {
                int d = 0; long s = this.kids.length - 1;
                int[] acc = NO_NAMES;
                for (Term k : this.kids) { d = Math.max(d, k.depth); s = Math.min(MAX_SIZE, s + k.size); acc = union(acc, k.names); }
                names = acc; depth = d; size = s; break;
            }
            default:
                names = NO_NAMES; depth = 0; size = 1;
        }
    }

    private static int[] union(int[] a, int[] b) {
        if (a.length == 0) return b;
        if (b.length == 0) return a;
        int[] r = new int[a.length + b.length];
        int i = 0, j = 0, n = 0;
        while (i < a.length && j < b.length) {
            if (a[i] < b[j]) r[n++] = a[i++];
            else if (a[i] > b[j]) r[n++] = b[j++];
            else { r[n++] = a[i++]; j++; }
        }
        while (i < a.length) r[n++] = a[i++];
        while (j < b.length) r[n++] = b[j++];
        return n == r.length ? r : Arrays.copyOf(r, n);
    }

    /** does the concept name occur in the term? */
    public boolean has(int name) { return Arrays.binarySearch(names, name) >= 0; }

    public boolean isRestriction() { return kind == EX || kind == ALL; }

    /** is the term the literal A or the literal not A for the given concept name? */
    public boolean isAtomOf(int name) { return (kind == POS || kind == NEG) && sym == name; }

    /** structural key used by the factory only */
    boolean sameShape(Term o) {
        if (kind != o.kind || sym != o.sym || kids.length != o.kids.length) return false;
        for (int i = 0; i < kids.length; i++) if (kids[i] != o.kids[i]) return false;
        return true;
    }

    int shapeHash() { return hash; }

    @Override public int hashCode() { return id; }
    @Override public boolean equals(Object o) { return this == o; }
}
