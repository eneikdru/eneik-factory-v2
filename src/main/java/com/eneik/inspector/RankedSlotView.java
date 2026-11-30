package com.eneik.inspector;

import java.util.Objects;

/**
 * One ranked retrieval slot of a run, as exposed by the inspection API.
 *
 * <p>Field names are rigid: they match {@code RankedSlotView} in
 * {@code docs/api/retrieval-inspection.openapi.yaml} exactly.</p>
 */
public final class RankedSlotView {

    private final int rank;
    private final String entityCode;
    private final String slotCode;
    private final String tier;
    private final double baseWeight;
    private final double effectiveWeight;

    public RankedSlotView(
            int rank,
            String entityCode,
            String slotCode,
            String tier,
            double baseWeight,
            double effectiveWeight) {
        this.rank = rank;
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.slotCode = Objects.requireNonNull(slotCode, "slotCode");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.effectiveWeight = effectiveWeight;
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

    public String getTier() {
        return tier;
    }

    public double getBaseWeight() {
        return baseWeight;
    }

    public double getEffectiveWeight() {
        return effectiveWeight;
    }
}
