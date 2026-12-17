package proto;

import java.util.ArrayList;
import java.util.List;

/**
 * Reader for a plain-text notation of ALCI ontologies, one axiom per line:
 *
 * <pre>
 *   C <= some r.(A and some s.A)          C ⊑ ∃r.(A ⊓ ∃s.A)
 *   A <= E                                A ⊑ E
 *   B <= all r.not A                      B ⊑ ∀r.¬A
 *   A == B or all r-.C                    A ≡ B ⊔ ∀r⁻.C
 * </pre>
 *
 * Keywords: top, bot, not, and, or, some (exists), all (forall, only); the symbols
 * ⊤ ⊥ ¬ ⊓ ⊔ ∃ ∀ ⊑ ≡ are accepted as well. An inverse role is written r- or r⁻.
 * A quantifier binds more tightly than "and", and "and" more tightly than "or".
 * Text after # is a comment. A line without "<=" or "==" is read as a clause, that is, top <= line.
 */
public final class DLParser {
    private List<String> toks;
    private int p;

    public static Ontology parse(String text) {
        Ontology o = new Ontology();
        DLParser parser = new DLParser();
        for (String line : text.split("\n")) {
            line = stripComment(line);
            if (line.trim().isEmpty()) continue;
            for (String ax : splitAxioms(line)) {
                if (ax.trim().isEmpty()) continue;
                parser.axiom(ax, o);
                o.logicalAxioms++;
            }
        }
        return o;
    }

    /** Removes a comment, which starts at a '#' outside angle brackets. */
    private static String stripComment(String line) {
        boolean in = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '<' && !line.startsWith("<=", i)) in = true;
            else if (c == '>') in = false;
            else if (c == '#' && !in) return line.substring(0, i);
        }
        return line;
    }

    /** Splits a line at the semicolons outside angle brackets. */
    private static List<String> splitAxioms(String line) {
        List<String> out = new ArrayList<>();
        boolean in = false; int from = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '<' && !line.startsWith("<=", i)) in = true;
            else if (c == '>') in = false;
            else if (c == ';' && !in) { out.add(line.substring(from, i)); from = i + 1; }
        }
        out.add(line.substring(from));
        return out;
    }

    /** Parses a single concept. */
    public static Raw concept(String text) {
        DLParser parser = new DLParser();
        parser.toks = tokenize(text); parser.p = 0;
        Raw c = parser.disjunction();
        if (parser.p != parser.toks.size()) throw new IllegalArgumentException("unexpected '" + parser.toks.get(parser.p) + "' in: " + text);
        return c;
    }

    private void axiom(String line, Ontology o) {
        toks = tokenize(line); p = 0;
        Raw left = disjunction();
        if (p == toks.size()) { o.add(Raw.TOP, left); return; }
        String op = toks.get(p++);
        Raw right = disjunction();
        if (p != toks.size()) throw new IllegalArgumentException("unexpected '" + toks.get(p) + "' in: " + line);
        if (op.equals("<=")) o.add(left, right);
        else if (op.equals("==")) o.addEquivalence(left, right);
        else throw new IllegalArgumentException("expected <= or == in: " + line);
    }

    private Raw disjunction() {
        List<Raw> ks = new ArrayList<>();
        ks.add(conjunction());
        while (p < toks.size() && toks.get(p).equals("or")) { p++; ks.add(conjunction()); }
        return ks.size() == 1 ? ks.get(0) : Raw.or(ks);
    }

    private Raw conjunction() {
        List<Raw> ks = new ArrayList<>();
        ks.add(unary());
        while (p < toks.size() && toks.get(p).equals("and")) { p++; ks.add(unary()); }
        return ks.size() == 1 ? ks.get(0) : Raw.and(ks);
    }

    private Raw unary() {
        if (p >= toks.size()) throw new IllegalArgumentException("unexpected end of input");
        String t = toks.get(p++);
        switch (t) {
            case "top": return Raw.TOP;
            case "bot": return Raw.BOT;
            case "not": return Raw.not(unary());
            case "(": {
                Raw c = disjunction();
                expect(")");
                return c;
            }
            case "some": case "all": {
                String role = unmark(toks.get(p++));
                boolean inv = false;
                if (p < toks.size() && toks.get(p).equals("-")) { inv = true; p++; }
                expect(".");
                Raw filler = unary();
                return t.equals("some") ? Raw.some(role, inv, filler) : Raw.all(role, inv, filler);
            }
            default:
                if (t.startsWith(NAME_MARK)) return Raw.name(t.substring(1));
                if (!isName(t)) throw new IllegalArgumentException("unexpected '" + t + "'");
                return Raw.name(t);
        }
    }

    private void expect(String s) {
        if (p >= toks.size() || !toks.get(p).equals(s))
            throw new IllegalArgumentException("expected '" + s + "'" + (p < toks.size() ? " but found '" + toks.get(p) + "'" : ""));
        p++;
    }

    private static boolean isNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '\'' || (c >= '₀' && c <= 'ₜ');
    }

    /** marks a token that was written in angle brackets: it is a name whatever its characters */
    static final String NAME_MARK = "\u0001";

    private static boolean isName(String t) { return !t.isEmpty() && isNameChar(t.charAt(0)); }

    private static String unmark(String t) { return t.startsWith(NAME_MARK) ? t.substring(1) : t; }

    /** A name as the text notation writes it: plain if it consists of letters, digits and underscores and is no keyword, otherwise in angle brackets. */
    public static String quote(String name) {
        boolean plain = !name.isEmpty();
        for (int i = 0; i < name.length() && plain; i++) plain = isNameChar(name.charAt(i));
        switch (name) { case "top": case "bot": case "not": case "and": case "or": case "some": case "all": case "exists": case "forall": case "only": plain = false; break; default: }
        return plain ? name : "<" + name + ">";
    }

    private static List<String> tokenize(String s) {
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) { i++; continue; }
            if (isNameChar(c)) {
                int j = i;
                while (j < s.length() && isNameChar(s.charAt(j))) j++;
                String w = s.substring(i, j);
                switch (w) {
                    case "exists": w = "some"; break;
                    case "forall": case "only": w = "all"; break;
                    default:
                }
                out.add(w); i = j; continue;
            }
            if (s.startsWith("<=", i)) { out.add("<="); i += 2; continue; }
            if (c == '<') {                                   // a full name such as an IRI, written <...>
                int j = s.indexOf('>', i);
                if (j < 0) throw new IllegalArgumentException("'<' without '>' in: " + s);
                out.add(NAME_MARK + s.substring(i + 1, j)); i = j + 1; continue;
            }
            if (s.startsWith("==", i)) { out.add("=="); i += 2; continue; }
            if (s.startsWith("^-", i)) { out.add("-"); i += 2; continue; }
            switch (c) {
                case '⊑': out.add("<="); break;
                case '≡': out.add("=="); break;
                case '⊤': out.add("top"); break;
                case '⊥': out.add("bot"); break;
                case '¬': case '~': out.add("not"); break;
                case '⊓': case '&': out.add("and"); break;
                case '⊔': case '|': out.add("or"); break;
                case '∃': out.add("some"); break;
                case '∀': out.add("all"); break;
                case '⁻': case '-': out.add("-"); break;
                case '(': case ')': case '.': out.add(String.valueOf(c)); break;
                default: throw new IllegalArgumentException("unexpected character '" + c + "' in: " + s);
            }
            i++;
        }
        return out;
    }
}
