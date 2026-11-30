package com.example.registry;

import java.math.BigDecimal;
import java.util.Objects;

/** A registered entity carrying its tier and the tier's base/max weights. */
public final class EntityWeight {

    private final String entityCode;
    private final WeightTier tier;

    public EntityWeight(String entityCode, WeightTier tier) {
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.tier = Objects.requireNonNull(tier, "tier");
    }

    public String entityCode() {
        return entityCode;
    }

    public WeightTier tier() {
        return tier;
    }

    public BigDecimal baseWeight() {
        return tier.baseWeight();
    }

    public BigDecimal maxWeight() {
        return tier.maxWeight();
    }
}
