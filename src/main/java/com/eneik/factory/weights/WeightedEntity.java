package com.eneik.factory.weights;

import java.util.Objects;

/**
 * A stored entity as seen by the weight read model.
 *
 * <p>Only the fields required to compute the effective weight are carried here; the read model
 * never loads the full history of an entity.</p>
 */
public final class WeightedEntity {

    private final String entityId;
    private final Tier tier;
    private final double rawWeight;

    public WeightedEntity(String entityId, Tier tier, double rawWeight) {
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.rawWeight = rawWeight;
    }

    public String entityId() {
        return entityId;
    }

    public Tier tier() {
        return tier;
    }

    public double rawWeight() {
        return rawWeight;
    }

    /**
     * Computes the effective weight: the raw weight clamped into the tier's
     * {@code [baseWeight, ceilingWeight]} band.
     *
     * <p>Clamping is monotonic, so ordering by effective weight preserves ordering by raw
     * weight within a tier.</p>
     */
    public double effectiveWeight() {
        double floor = tier.baseWeight();
        double ceiling = tier.ceilingWeight();
        if (rawWeight < floor) {
            return floor;
        }
        if (rawWeight > ceiling) {
            return ceiling;
        }
        return rawWeight;
    }
}
