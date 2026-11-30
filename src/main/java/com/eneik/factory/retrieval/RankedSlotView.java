package com.eneik.factory.retrieval;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One ranked retrieval slot as exposed by the retrieval inspection API.
 *
 * <p>Field names are part of the public contract and are rigid: they are used
 * identically by the controller, the service and the tests.</p>
 */
public final class RankedSlotView {

    private final int slotIndex;
    private final String entityCode;
    private final String tierCode;
    private final BigDecimal baseWeight;
    private final BigDecimal effectiveWeight;
    private final int tieBreakOrdinal;

    public RankedSlotView(
            int slotIndex,
            String entityCode,
            String tierCode,
            BigDecimal baseWeight,
            BigDecimal effectiveWeight,
            int tieBreakOrdinal) {
        this.slotIndex = slotIndex;
        this.entityCode = Objects.requireNonNull(entityCode, "entityCode");
        this.tierCode = Objects.requireNonNull(tierCode, "tierCode");
        this.baseWeight = Objects.requireNonNull(baseWeight, "baseWeight");
        this.effectiveWeight = Objects.requireNonNull(effectiveWeight, "effectiveWeight");
        this.tieBreakOrdinal = tieBreakOrdinal;
    }

    public int getSlotIndex() {
        return slotIndex;
    }

    public String getEntityCode() {
        return entityCode;
    }

    public String getTierCode() {
        return tierCode;
    }

    public BigDecimal getBaseWeight() {
        return baseWeight;
    }

    public BigDecimal getEffectiveWeight() {
        return effectiveWeight;
    }

    public int getTieBreakOrdinal() {
        return tieBreakOrdinal;
    }
}
