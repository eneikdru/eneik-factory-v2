package com.eneik.factory.weight;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Result of resolving an effective weight.
 *
 * <p>Carries the resolved value and the term that decided it, so that callers
 * can state whether the product or the cap won. This is required by the
 * acceptance criteria: the response must state which term decided the result.
 */
public final class EffectiveWeight {

    /** Which term decided the effective weight. */
    public enum DecidedBy {
        PRODUCT,
        CAP
    }

    private final BigDecimal value;
    private final DecidedBy decidedBy;
    private final Tier tier;
    private final BigDecimal runtimeMultiplier;

    public EffectiveWeight(BigDecimal value, DecidedBy decidedBy, Tier tier, BigDecimal runtimeMultiplier) {
        this.value = Objects.requireNonNull(value, "value");
        this.decidedBy = Objects.requireNonNull(decidedBy, "decidedBy");
        this.tier = Objects.requireNonNull(tier, "tier");
        this.runtimeMultiplier = Objects.requireNonNull(runtimeMultiplier, "runtimeMultiplier");
    }

    public BigDecimal value() {
        return value;
    }

    public DecidedBy decidedBy() {
        return decidedBy;
    }

    public Tier tier() {
        return tier;
    }

    public BigDecimal runtimeMultiplier() {
        return runtimeMultiplier;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof EffectiveWeight)) {
            return false;
        }
        EffectiveWeight that = (EffectiveWeight) other;
        return value.compareTo(that.value) == 0
                && decidedBy == that.decidedBy
                && tier == that.tier
                && runtimeMultiplier.compareTo(that.runtimeMultiplier) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(value.stripTrailingZeros(), decidedBy, tier, runtimeMultiplier.stripTrailingZeros());
    }

    @Override
    public String toString() {
        return "EffectiveWeight{value=" + value.toPlainString()
                + ", decidedBy=" + decidedBy
                + ", tier=" + tier
                + ", runtimeMultiplier=" + runtimeMultiplier.toPlainString()
                + '}';
    }
}
