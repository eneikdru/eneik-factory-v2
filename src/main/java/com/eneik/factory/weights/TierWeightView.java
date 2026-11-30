package com.eneik.factory.weights;

import java.util.List;
import java.util.Objects;

/**
 * Response shape of the operator weight read model for a single tier.
 *
 * <p>The tier is always echoed, including when the collection is empty, so the
 * caller can distinguish "no entities in this tier" from "tier not requested".
 */
public record TierWeightView(
        WeightTier tier,
        List<WeightedEntityRow> entities) {

    public TierWeightView {
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(entities, "entities");
        entities = List.copyOf(entities);
    }
}
