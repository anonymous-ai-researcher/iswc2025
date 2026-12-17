package proto;

import java.util.ArrayList;
import java.util.List;

/**
 * Restriction of an OWL ontology to ALCI. Every logical axiom is either translated exactly into
 * concept inclusions or dropped, with the reason recorded.
 *
 * Translated: SubClassOf, EquivalentClasses, DisjointClasses, DisjointUnion, ObjectPropertyDomain
 * (exists r.top SubClassOf C) and ObjectPropertyRange (top SubClassOf forall r.C), over the class
 * expressions Thing, Nothing, classes, complement, intersection, union, and existential and universal
 * restrictions on object properties and their inverses. Exact rewrites: at-least-0 is top, at-least-1 is
 * an existential restriction, at-most-0 and exactly-0 are universal restrictions on the complement.
 *
 * Dropped: every axiom that uses anything else (role inclusions and other role axioms, number
 * restrictions, nominals, self restrictions, datatypes, assertions about individuals, rules).
 */
final class OwlTranslator {
    static final String THING = "http://www.w3.org/2002/07/owl#Thing";
    static final String NOTHING = "http://www.w3.org/2002/07/owl#Nothing";
    static final String TOP_ROLE = "http://www.w3.org/2002/07/owl#topObjectProperty";
    static final String BOTTOM_ROLE = "http://www.w3.org/2002/07/owl#bottomObjectProperty";

    static final class Unsupported extends Exception {
        Unsupported(String reason) { super(reason); }
    }

    private final Ontology o;

    OwlTranslator(Ontology o) { this.o = o; }

    private static List<OwlNode> args(OwlNode n) {
        List<OwlNode> out = new ArrayList<>();
        for (OwlNode k : n.kids) if (!k.tag.equals("Annotation")) out.add(k);
        return out;
    }

    private static final class Role { String name; boolean inverse; }

    private Role role(OwlNode n) throws Unsupported {
        switch (n.tag) {
            case "ObjectProperty": case "IRI": {
                if (TOP_ROLE.equals(n.iri) || BOTTOM_ROLE.equals(n.iri)) throw new Unsupported("universal or empty role");
                Role r = new Role(); r.name = n.iri; return r;
            }
            case "ObjectInverseOf": {
                Role r = role(args(n).get(0)); r.inverse = !r.inverse; return r;
            }
            case "ObjectPropertyChain": throw new Unsupported("role chain");
            default:
                if (n.tag.startsWith("Data")) throw new Unsupported("datatype");
                throw new Unsupported("other: " + n.tag);
        }
    }

    private Raw concept(OwlNode n) throws Unsupported {
        List<OwlNode> k = args(n);
        switch (n.tag) {
            case "Class": case "IRI":
                if (THING.equals(n.iri)) return Raw.TOP;
                if (NOTHING.equals(n.iri)) return Raw.BOT;
                return Raw.name(n.iri);
            case "ObjectIntersectionOf": case "ObjectUnionOf": {
                List<Raw> cs = new ArrayList<>();
                for (OwlNode x : k) cs.add(concept(x));
                return n.tag.equals("ObjectIntersectionOf") ? Raw.and(cs) : Raw.or(cs);
            }
            case "ObjectComplementOf": return Raw.not(concept(k.get(0)));
            case "ObjectSomeValuesFrom": case "ObjectAllValuesFrom": {
                Role r = role(k.get(0));
                Raw c = concept(k.get(1));
                return n.tag.equals("ObjectSomeValuesFrom") ? Raw.some(r.name, r.inverse, c) : Raw.all(r.name, r.inverse, c);
            }
            case "ObjectMinCardinality": case "ObjectMaxCardinality": case "ObjectExactCardinality": {
                if (n.cardinality == null) throw new Unsupported("number restriction");
                int card = n.cardinality;
                Role r = role(k.get(0));
                Raw c = k.size() > 1 ? concept(k.get(1)) : Raw.TOP;
                if (n.tag.equals("ObjectMinCardinality") && card == 0) { o.rewrites++; return Raw.TOP; }
                if (n.tag.equals("ObjectMinCardinality") && card == 1) { o.rewrites++; return Raw.some(r.name, r.inverse, c); }
                if (!n.tag.equals("ObjectMinCardinality") && card == 0) { o.rewrites++; return Raw.all(r.name, r.inverse, Raw.not(c)); }
                throw new Unsupported("number restriction");
            }
            case "ObjectHasValue": case "ObjectOneOf": throw new Unsupported("nominal");
            case "ObjectHasSelf": throw new Unsupported("self restriction");
            default:
                if (n.tag.startsWith("Data")) throw new Unsupported("datatype");
                throw new Unsupported("other: " + n.tag);
        }
    }

    /** Is the element something other than a logical axiom? */
    static boolean nonLogical(String tag) {
        switch (tag) {
            case "Declaration": case "Prefix": case "Import": case "Annotation": case "AnnotationAssertion":
            case "SubAnnotationPropertyOf": case "AnnotationPropertyDomain": case "AnnotationPropertyRange":
                return true;
            default: return false;
        }
    }

    /** Translates one element of the ontology document. */
    void axiom(OwlNode n) {
        if (nonLogical(n.tag)) return;
        o.logicalAxioms++;
        List<Raw[]> out = new ArrayList<>();
        List<Raw[]> equivalences = new ArrayList<>();
        try {
            List<OwlNode> k = args(n);
            switch (n.tag) {
                case "SubClassOf":
                    out.add(new Raw[]{concept(k.get(0)), concept(k.get(1))}); break;
                case "EquivalentClasses": {
                    List<Raw> cs = new ArrayList<>();
                    for (OwlNode x : k) cs.add(concept(x));
                    for (int i = 1; i < cs.size(); i++) equivalences.add(new Raw[]{cs.get(0), cs.get(i)});
                    break;
                }
                case "DisjointClasses": {
                    List<Raw> cs = new ArrayList<>();
                    for (OwlNode x : k) cs.add(concept(x));
                    for (int i = 0; i < cs.size(); i++) for (int j = i + 1; j < cs.size(); j++)
                        out.add(new Raw[]{Raw.and(cs.get(i), cs.get(j)), Raw.BOT});
                    break;
                }
                case "DisjointUnion": {
                    Raw a = concept(k.get(0));
                    List<Raw> cs = new ArrayList<>();
                    for (int i = 1; i < k.size(); i++) cs.add(concept(k.get(i)));
                    equivalences.add(new Raw[]{a, Raw.or(cs)});
                    for (int i = 0; i < cs.size(); i++) for (int j = i + 1; j < cs.size(); j++)
                        out.add(new Raw[]{Raw.and(cs.get(i), cs.get(j)), Raw.BOT});
                    break;
                }
                case "ObjectPropertyDomain": {
                    Role r = role(k.get(0));
                    out.add(new Raw[]{Raw.some(r.name, r.inverse, Raw.TOP), concept(k.get(1))}); break;
                }
                case "ObjectPropertyRange": {
                    Role r = role(k.get(0));
                    out.add(new Raw[]{Raw.TOP, Raw.all(r.name, r.inverse, concept(k.get(1)))}); break;
                }
                case "SubObjectPropertyOf": case "EquivalentObjectProperties": case "InverseObjectProperties":
                case "SymmetricObjectProperty":
                    throw new Unsupported("role inclusion");
                case "TransitiveObjectProperty": throw new Unsupported("transitivity");
                case "FunctionalObjectProperty": case "InverseFunctionalObjectProperty": throw new Unsupported("number restriction");
                case "ReflexiveObjectProperty": case "IrreflexiveObjectProperty": case "AsymmetricObjectProperty":
                case "DisjointObjectProperties":
                    throw new Unsupported("other role axiom");
                case "ClassAssertion": case "ObjectPropertyAssertion": case "DataPropertyAssertion": case "SameIndividual":
                case "DifferentIndividuals": case "NegativeObjectPropertyAssertion": case "NegativeDataPropertyAssertion":
                    throw new Unsupported("assertion about individuals");
                case "DLSafeRule": throw new Unsupported("rule");
                case "HasKey": throw new Unsupported("key");
                default:
                    if (n.tag.contains("Data")) throw new Unsupported("datatype");
                    throw new Unsupported("other: " + n.tag);
            }
        } catch (Unsupported e) {
            o.drop(e.getMessage());
            return;
        } catch (IndexOutOfBoundsException e) {
            o.drop("malformed: " + n.tag);
            return;
        }
        for (Raw[] e : equivalences) o.addEquivalence(e[0], e[1]);
        for (Raw[] ci : out) o.add(ci[0], ci[1]);
    }
}
