package com.eneik.registry;

import java.math.BigDecimal;
import java.util.Objects;

/** A registered entity carrying its tier and the weights resolved from the tier table. */
public final class RegistryEntity {

    private final String entityCode;
    private final TierWeight tier;

    public RegistryEntity(String entityCode, TierWeight tier) {
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.tier = Objects.requireNonNull(tier, "tier");
    }

    public String entityCode() {
        return entityCode;
    }

    public TierWeight tier() {
        return tier;
    }

    public String tierCode() {
        return tier.tierCode();
    }

    public BigDecimal baseWeight() {
        return tier.baseWeight();
    }

    public BigDecimal maxWeight() {
        return tier.maxWeight();
    }

    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        return tier.effectiveWeight(runtimeMultiplier);
    }
}
