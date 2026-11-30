package com.eneik.ontology;

import java.util.List;

/** Parsed, validated view of the anonymised ontology registry. */
public record OntologyRegistry(int version, List<Slot> slots, List<Entity> entities) {

    public record Slot(String id, String label) {
    }

    public record Entity(String id, String tier, double baseWeight, double maxWeight, String slot) {
    }
}
