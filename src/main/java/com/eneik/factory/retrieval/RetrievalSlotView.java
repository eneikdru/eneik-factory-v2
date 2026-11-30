package com.eneik.factory.retrieval;

import java.util.Objects;

/**
 * One ranked retrieval slot as exposed by the inspection API.
 *
 * <p>Field names are rigid: {@code slotId}, {@code entityCode}, {@code rank},
 * {@code effectiveWeight}, {@code tier} and {@code tieBreak} mean the same thing
 * in every response of this contract.
 */
public final class RetrievalSlotView {

    private final String slotId;
    private final String entityCode;
    private final int rank;
    private final double effectiveWeight;
    private final String tier;
    private final String tieBreak;

    public RetrievalSlotView(
            String slotId,
            String entityCode,
            int rank,
            double effectiveWeight,
            String tier,
            String tieBreak) {
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.rank = rank;
        this.effectiveWeight = effectiveWeight;
        this.tier = Objects.requireNonNull(tier, "tier");
        this.tieBreak = Objects.requireNonNull(tieBreak, "tieBreak");
    }

    public String getSlotId() {
        return slotId;
    }

    public String getEntityCode() {
        return entityCode;
    }

    public int getRank() {
        return rank;
    }

    public double getEffectiveWeight() {
        return effectiveWeight;
    }

    public String getTier() {
        return tier;
    }

    public String getTieBreak() {
        return tieBreak;
    }
}
