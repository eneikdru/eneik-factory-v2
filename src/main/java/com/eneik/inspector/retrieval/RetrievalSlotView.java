package com.eneik.inspector.retrieval;

import java.util.Objects;

/**
 * One ranked retrieval slot as exposed by the inspection API.
 *
 * <p>Field names are rigid designators: {@code slotIndex}, {@code entityCode},
 * {@code effectiveWeight}, {@code tier} and {@code tieBreak} mean the same thing
 * in the controller, the service and the tests.</p>
 */
public final class RetrievalSlotView {

    private final int slotIndex;
    private final String entityCode;
    private final double effectiveWeight;
    private final String tier;
    private final String tieBreak;

    public RetrievalSlotView(int slotIndex, String entityCode, double effectiveWeight, String tier, String tieBreak) {
        this.slotIndex = slotIndex;
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.effectiveWeight = effectiveWeight;
        this.tier = Objects.requireNonNull(tier, "tier");
        this.tieBreak = Objects.requireNonNull(tieBreak, "tieBreak");
    }

    public int getSlotIndex() {
        return slotIndex;
    }

    public String getEntityCode() {
        return entityCode;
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
