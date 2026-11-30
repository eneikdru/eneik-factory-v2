package com.eneik.factory.weights;

import java.util.Objects;

/**
 * A stored entity as seen by the effective-weight read model.
 *
 * <p>{@code entityCode} is the rigid designator (ENT-###);
 * {@code effectiveWeight} is the computed weight after tier caps are applied.
 */
public record WeightedEntity(String entityCode, Tier tier, double effectiveWeight) {

    public WeightedEntity {
        Objects.requireNonNull(entityCode, "entityCode");
        Objects.requireNonNull(tier, "tier");
        if (entityCode.isBlank()) {
            throw new IllegalArgumentException("entityCode must not be blank");
        }
        if (Double.isNaN(effectiveWeight) || Double.isInfinite(effectiveWeight)) {
            throw new IllegalArgumentException("effectiveWeight must be finite");
        }
    }
}
