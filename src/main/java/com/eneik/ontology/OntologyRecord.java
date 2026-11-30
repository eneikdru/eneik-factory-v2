package com.eneik.ontology;

/**
 * One anonymised ontology entity record.
 *
 * <p>Carries only coded identifiers and numeric weights; no human-readable
 * real name is permitted anywhere in this type.</p>
 */
public record OntologyRecord(
        String id,
        String tier,
        double baseWeight,
        double maxWeight,
        String slot) {
}
