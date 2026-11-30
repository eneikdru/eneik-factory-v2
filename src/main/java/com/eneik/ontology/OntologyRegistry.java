package com.eneik.ontology;

import java.util.List;
import java.util.Map;

/**
 * Immutable, parsed view of the anonymised ontology source of record.
 *
 * <p>The registry is a pure value object: it carries no behaviour that could
 * mutate it, so repeated reads are referentially transparent. All identifiers
 * are coded ({@code ENT-nnn}, {@code SLOT-nn}); no human-readable real name is
 * representable by this type at all, which is the strongest possible leak guard
 * at the type level.
 */
public final class OntologyRegistry {

    private final int schemaVersion;
    private final Map<String, TierPolicy> tierPolicy;
    private final List<Slot> slots;
    private final List<Entity> entities;

    public OntologyRegistry(
            int schemaVersion,
            Map<String, TierPolicy> tierPolicy,
            List<Slot> slots,
            List<Entity> entities) {
        this.schemaVersion = schemaVersion;
        this.tierPolicy = Map.copyOf(tierPolicy);
        this.slots = List.copyOf(slots);
        this.entities = List.copyOf(entities);
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public Map<String, TierPolicy> tierPolicy() {
        return tierPolicy;
    }

    public List<Slot> slots() {
        return slots;
    }

    public List<Entity> entities() {
        return entities;
    }

    /** Weight ceiling declared for a tier, or {@code null} when the tier is unknown. */
    public TierPolicy policyFor(String tier) {
        return tierPolicy.get(tier);
    }

    /** A fixed memory stratum (SLOT-00..SLOT-12). */
    public record Slot(String id, String label, String tier) {
    }

    /** A coded ontology entity (ENT-001..ENT-086). */
    public record Entity(
            String id,
            String slot,
            String tier,
            double baseWeight,
            double maxWeight) {
    }

    /** Declared base weight and hard ceiling for one tier. */
    public record TierPolicy(double baseWeight, double maxWeight) {
    }
}
