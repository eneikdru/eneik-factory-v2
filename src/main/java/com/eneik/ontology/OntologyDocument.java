package com.eneik.ontology;

import java.util.List;

/**
 * Parsed, validated ontology base document.
 */
public record OntologyDocument(int version, List<OntologySlot> slots, List<OntologyRecord> entities) {
}
