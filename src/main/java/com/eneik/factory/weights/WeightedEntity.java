package com.eneik.factory.weights;

/**
 * A stored entity as seen by the operator weight read model.
 *
 * <p>Carries only what the read model needs: the rigid entity code, its tier, and the
 * computed effective weight. No history rows are loaded.
 */
public final class WeightedEntity {

    private final String entityCode;
    private final Tier tier;
    private final double effectiveWeight;

    public WeightedEntity(String entityCode, Tier tier, double effectiveWeight) {
        if (entityCode == null || entityCode.trim().isEmpty()) {
            throw new IllegalArgumentException("entityCode must not be blank");
        }
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        this.entityCode = entityCode;
        this.tier = tier;
        this.effectiveWeight = effectiveWeight;
    }

    public String entityCode() {
        return entityCode;
    }

    public Tier tier() {
        return tier;
    }

    public double effectiveWeight() {
        return effectiveWeight;
    }
}
