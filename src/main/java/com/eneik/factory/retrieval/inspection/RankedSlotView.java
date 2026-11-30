package com.eneik.factory.retrieval.inspection;

import java.util.Objects;

/**
 * One ranked retrieval slot as exposed by the inspection API.
 *
 * <p>Field names are part of the public contract and must not be renamed
 * without versioning the endpoint.
 */
public final class RankedSlotView {

    private final int rank;
    private final String entityCode;
    private final String slotCode;
    private final double effectiveWeight;
    private final String tier;

    public RankedSlotView(int rank, String entityCode, String slotCode, double effectiveWeight, String tier) {
        this.rank = rank;
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.slotCode = Objects.requireNonNull(slotCode, "slotCode");
        this.effectiveWeight = effectiveWeight;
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

    public double getEffectiveWeight() {
        return effectiveWeight;
    }

    public String getTier() {
        return tier;
    }
}
