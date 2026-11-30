package com.eneik.retrieval.audit;

import java.util.Objects;

/**
 * One stored selection of a retrieval run: which slot was picked, with what
 * effective weight, and at which rank position it landed.
 */
public final class RetrievalSelection {

    private final String slotId;
    private final double effectiveWeight;
    private final int rankPosition;

    public RetrievalSelection(String slotId, double effectiveWeight, int rankPosition) {
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        if (effectiveWeight < 0.0d) {
            throw new IllegalArgumentException("effectiveWeight must be >= 0.0");
        }
        if (rankPosition < 0) {
            throw new IllegalArgumentException("rankPosition must be >= 0");
        }
        this.effectiveWeight = effectiveWeight;
        this.rankPosition = rankPosition;
    }

    public String slotId() {
        return slotId;
    }

    public double effectiveWeight() {
        return effectiveWeight;
    }

    public int rankPosition() {
        return rankPosition;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof RetrievalSelection)) {
            return false;
        }
        RetrievalSelection that = (RetrievalSelection) other;
        return Double.compare(effectiveWeight, that.effectiveWeight) == 0
                && rankPosition == that.rankPosition
                && slotId.equals(that.slotId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(slotId, effectiveWeight, rankPosition);
    }

    @Override
    public String toString() {
        return "RetrievalSelection{slotId='" + slotId + "', effectiveWeight=" + effectiveWeight
                + ", rankPosition=" + rankPosition + '}';
    }
}
