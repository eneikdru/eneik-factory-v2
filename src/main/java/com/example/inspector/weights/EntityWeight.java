package com.example.inspector.weights;

import java.util.Objects;

/**
 * A registered entity carrying its tier, base weight and maximum weight resolved from the
 * single tier table. The entity never stores its own copy of the tier numbers.
 */
public final class EntityWeight {

    private final String entityCode;
    private final TierWeight tierWeight;

    private EntityWeight(String entityCode, TierWeight tierWeight) {
        this.entityCode = entityCode;
        this.tierWeight = tierWeight;
    }

    /**
     * Resolves an entity against the tier table.
     *
     * @throws IllegalStateException when the entity code is blank or its tier is unknown; the
     *     message names the entity code only, so ingestion failures are deterministic and
     *     do not leak configuration internals
     */
    public static EntityWeight resolve(String entityCode, String tier, TierWeightTable table) {
        Objects.requireNonNull(table, "table");
        if (entityCode == null || entityCode.isBlank()) {
            throw new IllegalStateException("invalid entity code");
        }
        if (tier == null || tier.isBlank()) {
            throw new IllegalStateException("entity " + entityCode + ": unknown tier");
        }
        TierWeight weight;
        try {
            weight = table.require(tier);
        } catch (IllegalStateException e) {
            throw new IllegalStateException("entity " + entityCode + ": unknown tier");
        }
        return new EntityWeight(entityCode, weight);
    }

    public String entityCode() {
        return entityCode;
    }

    public String tier() {
        return tierWeight.tier();
    }

    public double baseWeight() {
        return tierWeight.baseWeight();
    }

    public double maxWeight() {
        return tierWeight.maxWeight();
    }

    public double effectiveWeight(double runtimeMultiplier) {
        return tierWeight.effectiveWeight(runtimeMultiplier);
    }
}
