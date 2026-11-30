package com.eneik.factory.weights;

import java.util.List;

/**
 * Result of a single-tier weight query: the echoed tier plus its sorted entities.
 */
public final class TierWeights {

    private final Tier tier;
    private final List<WeightedEntity> entities;

    public TierWeights(Tier tier, List<WeightedEntity> entities) {
        this.tier = tier;
        this.entities = List.copyOf(entities);
    }

    public Tier tier() {
        return tier;
    }

    public List<WeightedEntity> entities() {
        return entities;
    }
}
