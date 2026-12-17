package proto;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Checks of the extended simplification. Run: java proto.SimplifyChecks [seed] [rounds]
 * T1: the identities applied when terms are built. T2: on random clause sets, the set kept by
 * ClauseSet is a subset of the clauses added, every added clause that is no tautology includes all
 * literals of a kept clause, and no kept clause includes all literals of another kept clause.
 * T3: removing clauses again leaves the indexes consistent (the same checks hold after removals and re-additions).
 */
public final class SimplifyChecks {
    private static int failures = 0, checks = 0;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL " + what); }
    }

    private static boolean includes(TermFactory f, Term big, Term small) {
        Set<Term> b = new HashSet<>(Arrays.asList(f.literals(big)));
        for (Term l : f.literals(small)) if (!b.contains(l)) return false;
        return true;
    }

    public static void main(String[] args) {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 2026;
        int rounds = args.length > 1 ? Integer.parseInt(args[1]) : 2000;
        // T1
        {
            TermFactory f = new TermFactory();
            f.extended = true;
            int r = TermFactory.roleCode(f.role("r"), false), s = TermFactory.roleCode(f.role("s"), false);
            Term b = f.pos(f.concept("B")), nb = f.neg(f.concept("B")), c = f.pos(f.concept("C"));
            check(f.ex(r, f.BOT) == f.BOT, "exists r.bot");
            check(f.all(r, f.TOP) == f.TOP, "forall r.top");
            check(f.or(f.TOP, c) == f.TOP && f.or(f.BOT, c) == c, "top or C, bot or C");
            check(f.and(f.TOP, c) == c && f.and(f.BOT, c) == f.BOT, "top and C, bot and C");
            check(f.or(c, c) == c && f.and(c, c) == c, "C or C, C and C");
            check(f.or(b, nb) == f.TOP && f.and(b, nb) == f.BOT, "B or not B, B and not B");
            check(f.ex(r, f.and(b, c, nb)) == f.BOT, "exists r.(B and C and not B)");
            check(f.all(r, f.or(b, c, nb)) == f.TOP, "forall r.(B or C or not B)");
            check(f.or(f.all(r, b), c, f.ex(r, nb)) == f.TOP, "(forall r.B) or C or (exists r.not B)");
            check(f.and(f.all(r, b), c, f.ex(r, nb)) == f.BOT, "(forall r.B) and C and (exists r.not B)");
            check(f.or(f.all(r, b), f.ex(s, nb)) != f.TOP, "different roles are not complementary");
            check(f.or(f.all(r, b), f.ex(TermFactory.inverse(r), nb)) != f.TOP, "a role and its inverse are not complementary");
            check(f.ex(s, f.or(f.all(r, f.and(b, c)), f.ex(r, f.or(nb, f.neg(f.concept("C")))))) == f.ex(s, f.TOP), "nested complementary restrictions");
            check(f.negate(f.negate(f.ex(r, f.and(b, f.all(s, c))))) == f.ex(r, f.and(b, f.all(s, c))), "double negation");
            TermFactory p = new TermFactory();
            p.extended = false;
            int pr = TermFactory.roleCode(p.role("r"), false);
            Term pb = p.pos(p.concept("B")), pnb = p.neg(p.concept("B"));
            check(p.or(p.all(pr, pb), p.ex(pr, pnb)) != p.TOP, "with the paper's rules, complementary restrictions are kept");
        }
        // T2, T3
        Random rnd = new Random(seed);
        for (int round = 0; round < rounds; round++) {
            TermFactory f = new TermFactory();
            f.extended = true;
            int nNames = 2 + rnd.nextInt(5);
            List<Term> lits = new ArrayList<>();
            for (int i = 0; i < nNames; i++) { int n = f.concept("N" + i); lits.add(f.pos(n)); lits.add(f.neg(n)); }
            int r = TermFactory.roleCode(f.role("r"), false);
            int base = lits.size();
            for (int i = 0; i < base; i++) { lits.add(f.ex(r, lits.get(i))); lits.add(f.all(r, lits.get(i))); }
            ClauseSet v = new ClauseSet(f);
            List<Term> added = new ArrayList<>();
            int n = 5 + rnd.nextInt(60);
            for (int step = 0; step < n; step++) {
                if (!added.isEmpty() && rnd.nextInt(6) == 0) {
                    Term gone = added.remove(rnd.nextInt(added.size()));
                    v.remove(gone);
                    // what the removed clause had displaced must be offered again
                    for (Term a : new ArrayList<>(added)) v.add(a);
                    continue;
                }
                List<Term> ls = new ArrayList<>();
                int len = 1 + rnd.nextInt(4);
                for (int i = 0; i < len; i++) ls.add(lits.get(rnd.nextInt(lits.size())));
                Term c = f.or(ls);
                if (c == f.TOP) continue;
                added.add(c);
                v.add(c);
            }
            Set<Term> kept = v.all();
            boolean subsetOfAdded = true, covers = true, reduced = true;
            for (Term k : kept) if (!added.contains(k)) subsetOfAdded = false;
            for (Term a : added) { boolean some = false; for (Term k : kept) if (includes(f, a, k)) { some = true; break; } if (!some) covers = false; }
            for (Term k : kept) for (Term m : kept) if (k != m && includes(f, k, m)) reduced = false;
            long sym = 0; for (Term k : kept) sym += k.size;
            check(subsetOfAdded, "T2 kept clauses were added (round " + round + ")");
            check(covers, "T2 every added clause is covered (round " + round + ")");
            check(reduced, "T2 no kept clause includes another (round " + round + ")");
            check(sym == v.symbolCount(), "T3 symbol count (round " + round + ")");
            for (int name : new ArrayList<>(v.names())) for (Term c : v.clausesWith(name)) check(kept.contains(c), "T3 name index (round " + round + ")");
        }
        System.out.println(checks + " checks, " + failures + " failures");
        if (failures > 0) System.exit(1);
        System.out.println("ALL PASS");
    }
}
