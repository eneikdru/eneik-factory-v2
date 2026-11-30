package com.eneik.factory.weights;

import java.util.List;
import java.util.Objects;

/**
 * Read model projection: the tier echoed back together with its entities sorted by
 * effective weight descending. An empty tier is represented by an empty list, never null.
 */
public record TierWeightView(Tier tier, List<WeightedEntity> entities) {

    public TierWeightView {
        Objects.requireNonNull(tier, "tier");
        entities = entities == null ? List.of() : List.copyOf(entities);
    }
}
