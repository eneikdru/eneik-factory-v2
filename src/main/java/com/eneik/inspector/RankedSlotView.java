package com.eneik.inspector;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Read-only projection of a single ranked retrieval slot for a run.
 *
 * <p>Field names are rigid designators: they are serialized verbatim and must not be
 * renamed without a contract version bump.</p>
 */
public final class RankedSlotView {

    private final int rank;
    private final String entityCode;
    private final String slotCode;
    private final BigDecimal effectiveWeight;
    private final BigDecimal baseWeight;
    private final String tier;

    public RankedSlotView(int rank,
                          String entityCode,
                          String slotCode,
                          BigDecimal effectiveWeight,
                          BigDecimal baseWeight,
                          String tier) {
        this.rank = rank;
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.slotCode = Objects.requireNonNull(slotCode, "slotCode");
        this.effectiveWeight = Objects.requireNonNull(effectiveWeight, "effectiveWeight");
        this.baseWeight = Objects.requireNonNull(baseWeight, "baseWeight");
        this.tier = Objects.requireNonNull(tier, "tier");
    }

    public int getRank() {
        return rank;
    }

    public String getEntityCode() {
        return entityCode;
    }

    public String getSlotCode() {
        return slotCode;
    }

    public BigDecimal getEffectiveWeight() {
        return effectiveWeight;
    }

    public BigDecimal getBaseWeight() {
        return baseWeight;
    }

    public String getTier() {
        return tier;
    }
}
