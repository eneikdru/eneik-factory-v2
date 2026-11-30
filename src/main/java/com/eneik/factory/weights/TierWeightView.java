package com.eneik.factory.weights;

import java.util.List;
import java.util.Objects;

/**
 * Read-model projection of one tier's effective weights.
 *
 * <p>The tier is echoed even when the entity collection is empty, so an operator can
 * distinguish "tier exists but is empty" from "tier does not exist".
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

    public String tierDesignator() {
        return tier.designator();
    }

    public List<WeightedEntity> entities() {
        return entities;
    }
}
