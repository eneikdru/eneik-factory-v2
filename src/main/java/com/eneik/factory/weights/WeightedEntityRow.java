package com.eneik.factory.weights;

import java.util.Objects;

/**
 * One stored entity as seen by the weight read model.
 *
 * <p>This is the projection the read model consumes; it deliberately carries no
 * history and no audit columns so that a query never has to load all history
 * rows to answer a tier inspection.
 */
public record WeightedEntityRow(
        String entityCode,
        WeightTier tier,
        double effectiveWeight) {

    public WeightedEntityRow {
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
