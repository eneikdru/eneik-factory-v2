package com.eneik.factory.weights;

import java.util.List;
import java.util.Objects;

/**
 * Read-model projection of the effective weights for a single tier.
 *
 * <p>The tier is always echoed, even when {@code entities} is empty.
 */
public final class TierWeightView {

    private final Tier tier;
    private final List<WeightedEntity> entities;

    public TierWeightView(Tier tier, List<WeightedEntity> entities) {
        this.tier = Objects.requireNonNull(tier, "tier");
        this.entities = List.copyOf(Objects.requireNonNull(entities, "entities"));
    }

    public Tier tier() {
        return tier;
    }

    public List<WeightedEntity> entities() {
        return entities;
    }

    public boolean isEmpty() {
        return entities.isEmpty();
    }
}
