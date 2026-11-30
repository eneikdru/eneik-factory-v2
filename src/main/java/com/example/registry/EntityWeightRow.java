package com.example.registry;

import java.math.BigDecimal;
import java.util.Objects;

/** One row of the {@code entity_weight} table, as read from storage. */
public final class EntityWeightRow {

    private final String entityCode;
    private final String tierCode;
    private final BigDecimal baseWeight;
    private final BigDecimal maxWeight;

    public EntityWeightRow(String entityCode, String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.tierCode = Objects.requireNonNull(tierCode, "tierCode");
        this.baseWeight = Objects.requireNonNull(baseWeight, "baseWeight");
        this.maxWeight = Objects.requireNonNull(maxWeight, "maxWeight");
    }

    public String entityCode() {
        return entityCode;
    }

    public String tierCode() {
        return tierCode;
    }

    public BigDecimal baseWeight() {
        return baseWeight;
    }

    public BigDecimal maxWeight() {
        return maxWeight;
    }
}
