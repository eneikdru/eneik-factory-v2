package com.eneik.inspector;

import java.util.Objects;

/**
 * One ranked retrieval slot as exposed by the inspection API.
 *
 * <p>Field names are rigid designators: {@code slotIndex}, {@code entityCode},
 * {@code tier}, {@code baseWeight}, {@code effectiveWeight} mean the same thing
 * in the controller, the DTO and the tests.
 */
public final class RetrievalSlotView {

    private final int slotIndex;
    private final String entityCode;
    private final String tier;
    private final double baseWeight;
    private final double effectiveWeight;

    public RetrievalSlotView(
            int slotIndex,
            String entityCode,
            String tier,
            double baseWeight,
            double effectiveWeight) {
        this.slotIndex = slotIndex;
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.baseWeight = baseWeight;
        this.effectiveWeight = effectiveWeight;
    }

    public int getSlotIndex() {
        return slotIndex;
    }

    public String getEntityCode() {
        return entityCode;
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
