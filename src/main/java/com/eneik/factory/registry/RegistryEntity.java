package com.eneik.factory.registry;

import java.util.Objects;

/**
 * Immutable registry entity as loaded from docs/factory-2.0/ONTOLOGY_ENTITIES.json.
 */
public final class RegistryEntity {

    private final String id;
    private final EntityTier tier;
    private final double baseWeight;
    private final double maxWeight;

    public RegistryEntity(String id, EntityTier tier, double baseWeight, double maxWeight) {
        this.id = Objects.requireNonNull(id, "id");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public String id() {
        return id;
    }

    public EntityTier tier() {
        return tier;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double maxWeight() {
        return maxWeight;
    }
}
