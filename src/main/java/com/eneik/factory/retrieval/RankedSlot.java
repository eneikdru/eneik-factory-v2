package com.eneik.factory.retrieval;

import java.util.Objects;

/**
 * A single ranked memory slot of a retrieval run.
 *
 * <p>Field names are part of the public API contract and must not be renamed
 * without versioning the endpoint.
 */
public final class RankedSlot {

    private final int slotIndex;
    private final String entityId;
    private final double effectiveWeight;
    private final double baseWeight;
    private final String tier;

    public RankedSlot(int slotIndex, String entityId, double effectiveWeight, double baseWeight, String tier) {
        if (slotIndex < 0) {
            throw new IllegalArgumentException("slotIndex must be >= 0");
        }
        this.slotIndex = slotIndex;
        this.entityId = Objects.requireNonNull(entityId, "entityId");
        this.effectiveWeight = effectiveWeight;
        this.baseWeight = baseWeight;
        this.tier = Objects.requireNonNull(tier, "tier");
    }

    public int getSlotIndex() {
        return slotIndex;
    }

    public String getEntityId() {
        return entityId;
    }

    public double getEffectiveWeight() {
        return effectiveWeight;
    }

    public double getBaseWeight() {
        return baseWeight;
    }

    public String getTier() {
        return tier;
    }
}
