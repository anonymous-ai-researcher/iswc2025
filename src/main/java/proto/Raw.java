package proto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A concept as written in the input, before negation normal form and simplification. */
public final class Raw {
    public enum Op { TOP, BOT, NAME, NOT, AND, OR, SOME, ALL }

    public final Op op;
    public final String name;       // NAME: the concept name. SOME, ALL: the role name
    public final boolean inverse;   // SOME, ALL: the role is the inverse of the role name
    public final List<Raw> kids;

    private Raw(Op op, String name, boolean inverse, List<Raw> kids) {
        this.op = op; this.name = name; this.inverse = inverse; this.kids = kids;
    }

    public static final Raw TOP = new Raw(Op.TOP, null, false, new ArrayList<>());
    public static final Raw BOT = new Raw(Op.BOT, null, false, new ArrayList<>());
    public static Raw name(String n) { return new Raw(Op.NAME, n, false, new ArrayList<>()); }
    public static Raw not(Raw c) { return new Raw(Op.NOT, null, false, Arrays.asList(c)); }
    public static Raw and(List<Raw> cs) { return new Raw(Op.AND, null, false, cs); }
    public static Raw or(List<Raw> cs) { return new Raw(Op.OR, null, false, cs); }
    public static Raw and(Raw... cs) { return and(Arrays.asList(cs)); }
    public static Raw or(Raw... cs) { return or(Arrays.asList(cs)); }
    public static Raw some(String role, boolean inverse, Raw c) { return new Raw(Op.SOME, role, inverse, Arrays.asList(c)); }
    public static Raw all(String role, boolean inverse, Raw c) { return new Raw(Op.ALL, role, inverse, Arrays.asList(c)); }

    /** maximal nesting depth of role restrictions */
    public int roleDepth() {
        int d = 0;
        for (Raw k : kids) d = Math.max(d, k.roleDepth());
        return (op == Op.SOME || op == Op.ALL) ? d + 1 : d;
    }

    /** number of symbols */
    public long size() {
        long s = 1;
        if (op == Op.SOME || op == Op.ALL) s = 2;
        if (op == Op.AND || op == Op.OR) s = Math.max(0, kids.size() - 1);
        for (Raw k : kids) s += k.size();
        return s;
    }

    public boolean usesInverse() {
        if (inverse) return true;
        for (Raw k : kids) if (k.usesInverse()) return true;
        return false;
    }

    public boolean hasRestriction() {
        if (op == Op.SOME || op == Op.ALL) return true;
        for (Raw k : kids) if (k.hasRestriction()) return true;
        return false;
    }

    /** The concept in the notation of the paper; names are passed through the labeler if it is not null. */
    public String show(java.util.function.Function<String, String> labeler) {
        StringBuilder sb = new StringBuilder();
        show(sb, labeler, false);
        return sb.toString();
    }

    private void show(StringBuilder sb, java.util.function.Function<String, String> lab, boolean nested) {
        switch (op) {
            case TOP: sb.append('⊤'); break;
            case BOT: sb.append('⊥'); break;
            case NAME: sb.append(lab == null ? name : lab.apply(name)); break;
            case NOT: sb.append('¬'); kids.get(0).show(sb, lab, true); break;
            case SOME: case ALL:
                sb.append(op == Op.SOME ? '∃' : '∀').append(lab == null ? name : lab.apply(name));
                if (inverse) sb.append('⁻');
                sb.append('.');
                kids.get(0).show(sb, lab, true);
                break;
            default: {
                if (kids.isEmpty()) { sb.append(op == Op.AND ? '⊤' : '⊥'); break; }
                if (kids.size() == 1) { kids.get(0).show(sb, lab, nested); break; }
                if (nested) sb.append('(');
                for (int i = 0; i < kids.size(); i++) {
                    if (i > 0) sb.append(op == Op.AND ? " ⊓ " : " ⊔ ");
                    kids.get(i).show(sb, lab, true);
                }
                if (nested) sb.append(')');
            }
        }
    }

    public void collect(java.util.Set<String> concepts, java.util.Set<String> roles) {
        if (op == Op.NAME) concepts.add(name);
        if (op == Op.SOME || op == Op.ALL) roles.add(name);
        for (Raw k : kids) k.collect(concepts, roles);
    }
}
