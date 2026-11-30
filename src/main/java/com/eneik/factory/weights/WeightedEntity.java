package com.eneik.factory.weights;

import java.util.Objects;

/**
 * A stored entity together with its computed effective weight and owning tier.
 */
public record WeightedEntity(String entityCode, Tier tier, double effectiveWeight) {

    public WeightedEntity {
        Objects.requireNonNull(entityCode, "entityCode");
        Objects.requireNonNull(tier, "tier");
    }
}
