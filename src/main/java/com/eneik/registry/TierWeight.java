package com.eneik.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One row of the single-source tier table: tier code, base weight, maximum weight.
 * Immutable value object; the numeric constants live only in the migration seed.
 */
public final class TierWeight {

    private final String tierCode;
    private final BigDecimal baseWeight;
    private final BigDecimal maxWeight;

    public TierWeight(String tierCode, BigDecimal baseWeight, BigDecimal maxWeight) {
        this.tierCode = Objects.requireNonNull(tierCode, "tierCode");
        this.baseWeight = Objects.requireNonNull(baseWeight, "baseWeight");
        this.maxWeight = Objects.requireNonNull(maxWeight, "maxWeight");
    }

    public String tierCode() {
        return tierCode;
    }

    public BigDecimal baseWeight() {
        return baseWeight;
    }

    public BigDecimal maxWeight() {
        return maxWeight;
    }

    /**
     * Effective weight for a runtime multiplier, clamped to the tier ceiling.
     * T1 can therefore never exceed its hard ceiling of 1.5.
     */
    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        Objects.requireNonNull(runtimeMultiplier, "runtimeMultiplier");
        BigDecimal scaled = baseWeight.multiply(runtimeMultiplier);
        return scaled.compareTo(maxWeight) > 0 ? maxWeight : scaled;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TierWeight)) {
            return false;
        }
        TierWeight that = (TierWeight) other;
        return tierCode.equals(that.tierCode)
                && baseWeight.compareTo(that.baseWeight) == 0
                && maxWeight.compareTo(that.maxWeight) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(tierCode, baseWeight.stripTrailingZeros(), maxWeight.stripTrailingZeros());
    }

    @Override
    public String toString() {
        return "TierWeight{" + tierCode + ", base=" + baseWeight + ", max=" + maxWeight + '}';
    }
}
