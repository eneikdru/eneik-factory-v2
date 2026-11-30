package com.eneik.registry;

import java.util.Objects;

/** An entity registered with a tier; its weights come from the tier table. */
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
}
