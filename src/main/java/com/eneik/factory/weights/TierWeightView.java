package com.eneik.factory.weights;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * One tier's slice of the read model: the tier echoed back plus its entities
 * sorted by effective weight descending.
 *
 * <p>An empty tier is represented by an empty (never null) entity list, so the
 * caller can distinguish "tier exists but has no entities" from "tier does not
 * exist" (which is an {@link UnknownTierException}).</p>
 */
public final class TierWeightView {

    private final Tier tier;
    private final List<WeightedEntity> entities;

    public TierWeightView(Tier tier, List<WeightedEntity> entities) {
        this.tier = Objects.requireNonNull(tier, "tier");
        this.entities = Collections.unmodifiableList(
                Objects.requireNonNull(entities, "entities"));
    }

    public Tier tier() {
        return tier;
    }

    public List<WeightedEntity> entities() {
        return entities;
    }

    @Override
    public String toString() {
        return "TierWeightView{tier=" + tier + ", entities=" + entities + '}';
    }
}
