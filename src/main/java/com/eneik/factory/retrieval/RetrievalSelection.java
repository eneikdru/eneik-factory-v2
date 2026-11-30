package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A single retrieval selection persisted for audit and calibration.
 *
 * <p>Carries the selected slot id, its effective weight, the tie-break applied
 * (if any) and the rank position within the run. Immutable value object.</p>
 */
public final class RetrievalSelection {

    private final String slotId;
    private final BigDecimal effectiveWeight;
    private final String tieBreak;
    private final int rankPosition;

    public RetrievalSelection(String slotId, BigDecimal effectiveWeight, String tieBreak, int rankPosition) {
        this.slotId = Objects.requireNonNull(slotId, "slotId");
        this.effectiveWeight = Objects.requireNonNull(effectiveWeight, "effectiveWeight");
        this.tieBreak = tieBreak;
        this.rankPosition = rankPosition;
    }

    public String slotId() {
        return slotId;
    }

    public BigDecimal effectiveWeight() {
        return effectiveWeight;
    }

    public String tieBreak() {
        return tieBreak;
    }

    public int rankPosition() {
        return rankPosition;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof RetrievalSelection)) {
            return false;
        }
        RetrievalSelection that = (RetrievalSelection) o;
        return rankPosition == that.rankPosition
                && slotId.equals(that.slotId)
                && effectiveWeight.compareTo(that.effectiveWeight) == 0
                && Objects.equals(tieBreak, that.tieBreak);
    }

    @Override
    public int hashCode() {
        return Objects.hash(slotId, effectiveWeight.stripTrailingZeros(), tieBreak, rankPosition);
    }

    @Override
    public String toString() {
        return "RetrievalSelection{" +
                "slotId='" + slotId + '\'' +
                ", effectiveWeight=" + effectiveWeight +
                ", tieBreak='" + tieBreak + '\'' +
                ", rankPosition=" + rankPosition +
                '}';
    }
}
