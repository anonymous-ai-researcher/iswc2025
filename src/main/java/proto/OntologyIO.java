package proto;

import java.io.BufferedInputStream;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;

/**
 * Reading and writing of ontologies. Read: OWL/XML, OWL 2 functional syntax, and the text notation
 * of {@link DLParser}; the format is recognised from the content. Write: OWL 2 functional syntax
 * and the text notation. RDF/XML, Turtle and Manchester syntax are not read; convert such files to
 * OWL/XML or functional syntax first (for instance with Protege or ROBOT).
 */
public final class OntologyIO {
    private OntologyIO() { }

    public static Ontology read(File file) throws IOException {
        byte[] head = new byte[4096];
        int n;
        try (InputStream in = Files.newInputStream(file.toPath())) { n = Math.max(0, in.read(head)); }
        String start = new String(head, 0, n, StandardCharsets.UTF_8);
        String trimmed = start.replace("﻿", "").trim();
        // XML starts with a declaration, a comment, a doctype or an element; a text file may start with a name <http://...>
        if (trimmed.startsWith("<?") || trimmed.startsWith("<!") || trimmed.matches("(?s)^<[A-Za-z_][\\w.-]*(:[A-Za-z_][\\w.-]*)?[\\s>/].*") && !trimmed.matches("(?s)^<[A-Za-z][A-Za-z0-9+.-]*:[^\\s>]*>.*")) {
            if (start.contains("<rdf:RDF") || start.contains(":RDF "))
                throw new IOException("RDF/XML is not supported; save the ontology as OWL/XML or in functional syntax: " + file);
            return readOwlXml(file);
        }
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).replace("﻿", "");
        if (text.contains("Ontology(")) return readFunctional(text);
        return DLParser.parse(text);
    }

    // ---------------------------------------------------------------- OWL/XML

    private static String resolve(String base, String iri) {
        if (base == null || base.isEmpty() || iri.contains("://") || iri.startsWith("urn:")) return iri;
        try { return URI.create(base).resolve(iri).toString(); } catch (RuntimeException e) { return base + iri; }
    }

    static Ontology readOwlXml(File file) throws IOException {
        Ontology o = new Ontology();
        OwlTranslator tr = new OwlTranslator(o);
        Map<String, String> prefixes = new HashMap<>();
        prefixes.put("owl", "http://www.w3.org/2002/07/owl#");
        prefixes.put("rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        prefixes.put("rdfs", "http://www.w3.org/2000/01/rdf-schema#");
        prefixes.put("xsd", "http://www.w3.org/2001/XMLSchema#");
        String base = "";
        XMLInputFactory xf = XMLInputFactory.newInstance();
        xf.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        xf.setProperty("javax.xml.stream.isSupportingExternalEntities", Boolean.FALSE);
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file.toPath()), 1 << 16)) {
            XMLStreamReader x = xf.createXMLStreamReader(in);
            ArrayDeque<OwlNode> stack = new ArrayDeque<>();
            int depth = 0;
            while (x.hasNext()) {
                int ev = x.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    depth++;
                    String tag = x.getLocalName();
                    if (depth == 1) {
                        if (!tag.equals("Ontology")) throw new IOException("not an OWL/XML document (root element " + tag + "): " + file);
                        String b = x.getAttributeValue("http://www.w3.org/XML/1998/namespace", "base");
                        String oi = x.getAttributeValue(null, "ontologyIRI");
                        base = b != null ? b : oi != null ? oi : "";
                        if (oi != null) o.iri = oi;
                        continue;
                    }
                    OwlNode node = new OwlNode(tag);
                    String iri = x.getAttributeValue(null, "IRI");
                    String abbr = x.getAttributeValue(null, "abbreviatedIRI");
                    if (iri != null) node.iri = resolve(base, iri);
                    else if (abbr != null) {
                        int c = abbr.indexOf(':');
                        String p = c >= 0 ? prefixes.get(abbr.substring(0, c)) : null;
                        node.iri = p != null ? p + abbr.substring(c + 1) : abbr;
                    }
                    String card = x.getAttributeValue(null, "cardinality");
                    if (card != null) { try { node.cardinality = Integer.parseInt(card.trim()); } catch (NumberFormatException e) { /* left null */ } }
                    if (depth == 2 && tag.equals("Prefix")) {
                        String name = x.getAttributeValue(null, "name");
                        prefixes.put(name == null ? "" : name, x.getAttributeValue(null, "IRI"));
                    }
                    if (!stack.isEmpty()) stack.peek().kids.add(node);
                    stack.push(node);
                } else if (ev == XMLStreamConstants.END_ELEMENT) {
                    depth--;
                    if (depth >= 1) {
                        OwlNode done = stack.pop();
                        if (depth == 1) tr.axiom(done);
                    }
                }
            }
            x.close();
        } catch (javax.xml.stream.XMLStreamException e) {
            throw new IOException("cannot read " + file + ": " + e.getMessage(), e);
        }
        return o;
    }

    // ---------------------------------------------------------------- functional syntax

    static Ontology readFunctional(String text) throws IOException {
        Ontology o = new Ontology();
        OwlTranslator tr = new OwlTranslator(o);
        Map<String, String> prefixes = new HashMap<>();
        prefixes.put("owl:", "http://www.w3.org/2002/07/owl#");
        prefixes.put("rdf:", "http://www.w3.org/1999/02/22-rdf-syntax-ns#");
        prefixes.put("rdfs:", "http://www.w3.org/2000/01/rdf-schema#");
        prefixes.put("xsd:", "http://www.w3.org/2001/XMLSchema#");
        int[] pos = {0};
        int n = text.length();
        while (true) {
            skip(text, pos);
            if (pos[0] >= n) break;
            String head = word(text, pos);
            skip(text, pos);
            if (pos[0] >= n || text.charAt(pos[0]) != '(') throw new IOException("functional syntax: expected '(' after " + head);
            if (head.equals("Prefix")) {
                pos[0]++;
                skip(text, pos);
                int eq = text.indexOf('=', pos[0]);
                String name = text.substring(pos[0], eq).trim();
                int lt = text.indexOf('<', eq), gt = text.indexOf('>', lt);
                prefixes.put(name, text.substring(lt + 1, gt));
                pos[0] = text.indexOf(')', gt) + 1;
            } else if (head.equals("Ontology")) {
                pos[0]++;
                skip(text, pos);
                // optional ontology IRI and version IRI
                for (int k = 0; k < 2; k++) {
                    skip(text, pos);
                    if (pos[0] < n && text.charAt(pos[0]) == '<') {
                        int gt = text.indexOf('>', pos[0]);
                        if (k == 0) o.iri = text.substring(pos[0] + 1, gt);
                        pos[0] = gt + 1;
                    }
                }
                while (true) {
                    skip(text, pos);
                    if (pos[0] >= n) throw new IOException("functional syntax: unexpected end of file");
                    if (text.charAt(pos[0]) == ')') { pos[0]++; break; }
                    tr.axiom(node(text, pos, prefixes));
                }
            } else throw new IOException("functional syntax: unexpected " + head);
        }
        return o;
    }

    private static void skip(String s, int[] p) {
        while (p[0] < s.length()) {
            char c = s.charAt(p[0]);
            if (Character.isWhitespace(c)) p[0]++;
            else if (c == '#') { while (p[0] < s.length() && s.charAt(p[0]) != '\n') p[0]++; }
            else break;
        }
    }

    private static String word(String s, int[] p) {
        int i = p[0];
        while (i < s.length()) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == '(' || c == ')' || c == '<' || c == '"') break;
            i++;
        }
        String w = s.substring(p[0], i);
        p[0] = i;
        return w;
    }

    private static OwlNode node(String s, int[] p, Map<String, String> prefixes) throws IOException {
        skip(s, p);
        char c = s.charAt(p[0]);
        if (c == '<') {
            int gt = s.indexOf('>', p[0]);
            OwlNode n = new OwlNode("IRI");
            n.iri = s.substring(p[0] + 1, gt);
            p[0] = gt + 1;
            return n;
        }
        if (c == '"') {
            int i = p[0] + 1;
            while (i < s.length() && s.charAt(i) != '"') { if (s.charAt(i) == '\\') i++; i++; }
            p[0] = i + 1;
            // datatype or language tag
            if (s.startsWith("^^", p[0])) { p[0] += 2; node(s, p, prefixes); }
            else if (p[0] < s.length() && s.charAt(p[0]) == '@') word(s, p);
            return new OwlNode("Literal");
        }
        String w = word(s, p);
        if (w.isEmpty()) throw new IOException("functional syntax: unexpected '" + c + "' at position " + p[0]);
        int save = p[0];
        skip(s, p);
        if (p[0] < s.length() && s.charAt(p[0]) == '(') {
            p[0]++;
            OwlNode n = new OwlNode(w);
            while (true) {
                skip(s, p);
                if (p[0] >= s.length()) throw new IOException("functional syntax: unexpected end of file");
                if (s.charAt(p[0]) == ')') { p[0]++; break; }
                n.kids.add(node(s, p, prefixes));
            }
            if (w.endsWith("Cardinality") && !n.kids.isEmpty() && n.kids.get(0).tag.equals("Number")) {
                n.cardinality = n.kids.get(0).cardinality;
                n.kids.remove(0);
            }
            return n;
        }
        p[0] = save;
        if (w.matches("[0-9]+")) {
            OwlNode n = new OwlNode("Number");
            n.cardinality = Integer.parseInt(w);
            return n;
        }
        if (w.startsWith("_:")) return new OwlNode("AnonymousIndividual");
        int colon = w.indexOf(':');
        OwlNode n = new OwlNode("IRI");
        String pre = colon >= 0 ? prefixes.get(w.substring(0, colon + 1)) : null;
        n.iri = pre != null ? pre + w.substring(colon + 1) : w;
        return n;
    }

    // ---------------------------------------------------------------- writing

    /** IRI under which a definer is written */
    public static final String DEFINER_IRI = "http://proto.example/definer#";

    private static String iri(String name, boolean definer) {
        if (definer) return "<" + DEFINER_IRI + name + ">";
        if (name.contains(":")) return "<" + name + ">";
        return "<http://example.org/" + name + ">";
    }

    private static void functional(TermFactory f, Term t, StringBuilder sb) {
        switch (t.kind) {
            case Term.TOP: sb.append("owl:Thing"); break;
            case Term.BOT: sb.append("owl:Nothing"); break;
            case Term.POS: sb.append(iri(f.conceptName(t.sym), f.isDefiner(t.sym))); break;
            case Term.NEG: sb.append("ObjectComplementOf(").append(iri(f.conceptName(t.sym), f.isDefiner(t.sym))).append(')'); break;
            case Term.EX: case Term.ALL:
                sb.append(t.kind == Term.EX ? "ObjectSomeValuesFrom(" : "ObjectAllValuesFrom(");
                if (TermFactory.isInverse(t.sym)) sb.append("ObjectInverseOf(").append(iri(f.roleName(t.sym), false)).append(')');
                else sb.append(iri(f.roleName(t.sym), false));
                sb.append(' ');
                functional(f, t.kids[0], sb);
                sb.append(')');
                break;
            default:
                sb.append(t.kind == Term.AND ? "ObjectIntersectionOf(" : "ObjectUnionOf(");
                for (int i = 0; i < t.kids.length; i++) { if (i > 0) sb.append(' '); functional(f, t.kids[i], sb); }
                sb.append(')');
        }
    }

    /**
     * The axiom for a clause: the concept names that occur negated as literals form the left-hand
     * side, the other literals the right-hand side. For instance, the clause (not A) or (not B) or C or
     * (exists r.D) is written as SubClassOf(ObjectIntersectionOf(A B) ObjectUnionOf(C ObjectSomeValuesFrom(r D))).
     */
    public static String axiom(TermFactory f, Term clause) {
        List<Term> left = new ArrayList<>(), right = new ArrayList<>();
        for (Term l : f.literals(clause)) { if (l.kind == Term.NEG) left.add(f.pos(l.sym)); else right.add(l); }
        StringBuilder sb = new StringBuilder("SubClassOf(");
        functional(f, f.and(left), sb);
        sb.append(' ');
        functional(f, f.or(right), sb);
        sb.append(')');
        return sb.toString();
    }

    public static void writeFunctional(TermFactory f, ClauseSet v, String ontologyIri, File file) throws IOException {
        TreeSet<Integer> concepts = new TreeSet<>(), roles = new TreeSet<>();
        for (Term c : v.all()) { for (int n : c.names) concepts.add(n); collectRoles(c, roles); }
        try (Writer w = new BufferedWriter(new OutputStreamWriter(Files.newOutputStream(file.toPath()), StandardCharsets.UTF_8))) {
            w.write("Prefix(owl:=<http://www.w3.org/2002/07/owl#>)\n");
            w.write("Ontology(<" + ontologyIri + ">\n");
            for (int c : concepts) w.write("Declaration(Class(" + iri(f.conceptName(c), f.isDefiner(c)) + "))\n");
            for (int r : roles) w.write("Declaration(ObjectProperty(" + iri(f.roleName(2 * r), false) + "))\n");
            List<String> axioms = new ArrayList<>();
            for (Term c : v.all()) axioms.add(axiom(f, c));
            java.util.Collections.sort(axioms);
            for (String a : axioms) { w.write(a); w.write('\n'); }
            w.write(")\n");
        }
    }

    private static void collectRoles(Term t, TreeSet<Integer> roles) {
        if (t.isRestriction()) roles.add(t.sym >> 1);
        for (Term k : t.kids) collectRoles(k, roles);
    }

    /** Writes the clauses in the notation of the paper, one per line, as concept inclusions. */
    public static void writeText(TermFactory f, ClauseSet v, File file) throws IOException {
        List<String> lines = new ArrayList<>();
        java.util.function.Function<String, String> keep = f.labeler;
        f.labeler = keep == null ? DLParser::quote : n -> DLParser.quote(keep.apply(n));      // full names go in angle brackets, so that the file reads back
        try { for (Term c : v.all()) lines.add(inclusion(f, c)); } finally { f.labeler = keep; }
        java.util.Collections.sort(lines);
        Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
    }

    /** The clause as a concept inclusion in the notation of the paper. */
    public static String inclusion(TermFactory f, Term clause) {
        List<Term> left = new ArrayList<>(), right = new ArrayList<>();
        for (Term l : f.literals(clause)) { if (l.kind == Term.NEG) left.add(f.pos(l.sym)); else right.add(l); }
        return f.show(f.and(left)) + " ⊑ " + f.show(f.or(right));
    }
}
