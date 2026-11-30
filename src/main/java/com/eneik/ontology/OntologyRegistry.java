package com.eneik.ontology;

import java.util.List;
import java.util.Map;

/**
 * Immutable, validated view of the anonymised ontology registry.
 *
 * <p>Entities are addressed only by their coded identifiers (ENT-xxx) and slots by
 * SLOT-xx. No human-readable real name is part of this model by construction.
 */
public final class OntologyRegistry {

    private final int schemaVersion;
    private final List<Slot> slots;
    private final List<Entity> entities;
    private final Map<String, Slot> slotsById;
    private final Map<String, Entity> entitiesById;

    public OntologyRegistry(
            int schemaVersion,
            List<Slot> slots,
            List<Entity> entities,
            Map<String, Slot> slotsById,
            Map<String, Entity> entitiesById) {
        this.schemaVersion = schemaVersion;
        this.slots = List.copyOf(slots);
        this.entities = List.copyOf(entities);
        this.slotsById = Map.copyOf(slotsById);
        this.entitiesById = Map.copyOf(entitiesById);
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public List<Slot> slots() {
        return slots;
    }

    public List<Entity> entities() {
        return entities;
    }

    public Slot slot(String id) {
        return slotsById.get(id);
    }

    public Entity entity(String id) {
        return entitiesById.get(id);
    }

    /** A coded slot record. */
    public record Slot(String id, String label) {
    }

    /** A coded entity record with its weighting tier and slot reference. */
    public record Entity(String id, String tier, double baseWeight, double maxWeight, String slot) {
    }
}
