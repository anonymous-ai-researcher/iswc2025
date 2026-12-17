package proto;

import java.util.ArrayList;
import java.util.List;

/** An element of an OWL document, read from OWL/XML or from functional syntax. */
final class OwlNode {
    final String tag;
    /** the full IRI of an entity (Class, ObjectProperty, a bare IRI in functional syntax); otherwise null */
    String iri;
    /** the number of a cardinality restriction; otherwise null */
    Integer cardinality;
    final List<OwlNode> kids = new ArrayList<>();

    OwlNode(String tag) { this.tag = tag; }
}
