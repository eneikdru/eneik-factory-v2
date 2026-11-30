package com.eneik.registry;

import java.util.Objects;

/**
 * Immutable ontology entity definition loaded from ONTOLOGY_ENTITIES.json.
 */
public final class EntityDefinition {

    private final String id;
    private final Tier tier;
    private final double baseWeight;
    private final double maxWeight;

    public EntityDefinition(String id, Tier tier, double baseWeight, double maxWeight) {
        this.id = Objects.requireNonNull(id, "id");
        this.tier = Objects.requireNonNull(tier, "tier");
        if (!Double.isFinite(baseWeight) || baseWeight < 0.0) {
            throw new IllegalArgumentException("baseWeight must be finite and non-negative");
        }
        if (!Double.isFinite(maxWeight) || maxWeight < baseWeight) {
            throw new IllegalArgumentException("maxWeight must be finite and >= baseWeight");
        }
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public String id() {
        return id;
    }

    public Tier tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }
}
