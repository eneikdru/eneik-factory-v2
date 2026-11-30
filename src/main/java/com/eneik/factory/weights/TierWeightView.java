package com.eneik.factory.weights;

import java.util.List;
import java.util.Objects;

/**
 * Read-model view for a single tier: the tier is always echoed, even when
 * the entity collection is empty.
 */
public record TierWeightView(Tier tier, List<WeightedEntity> entities) {

    public TierWeightView {
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(entities, "entities");
        entities = List.copyOf(entities);
    }
}
