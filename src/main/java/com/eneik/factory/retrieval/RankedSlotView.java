package com.eneik.factory.retrieval;

import java.util.Objects;

/**
 * One ranked slot of a retrieval run, as exposed by the inspection API.
 *
 * <p>Field names are rigid designators: they are identical in the persistence
 * layer, the service layer, the HTTP response and the OpenAPI document.
 */
public final class RankedSlotView {

    private final int rank;
    private final String entityCode;
    private final String slotCode;
    private final String tier;
    private final double baseWeight;
    private final double effectiveWeight;
    private final boolean weighted;

    public RankedSlotView(
            int rank,
            String entityCode,
            String slotCode,
            String tier,
            double baseWeight,
            double effectiveWeight,
            boolean weighted) {
        this.rank = rank;
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.slotCode = Objects.requireNonNull(slotCode, "slotCode");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.effectiveWeight = effectiveWeight;
        this.weighted = weighted;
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

    public boolean isWeighted() {
        return weighted;
    }
}
