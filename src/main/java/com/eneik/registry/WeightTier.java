package com.eneik.registry;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A single weight tier as stored in the {@code weight_tier} table.
 *
 * <p>The numeric constants are NOT declared here: they are read from the single
 * source of truth (the tier table) so that T3 &gt; T2 &gt; T1 is a stored fact
 * rather than an assumption repeated across code.
 */
public final class WeightTier {

    private final String code;
    private final BigDecimal baseWeight;
    private final BigDecimal maxWeight;

    public WeightTier(String code, BigDecimal baseWeight, BigDecimal maxWeight) {
        this.code = Objects.requireNonNull(code, "code");
        this.baseWeight = Objects.requireNonNull(baseWeight, "baseWeight");
        this.maxWeight = Objects.requireNonNull(maxWeight, "maxWeight");
    }

    public String code() {
        return code;
    }

    public BigDecimal baseWeight() {
        return baseWeight;
    }

    public BigDecimal maxWeight() {
        return maxWeight;
    }

    /**
     * Effective weight for a runtime multiplier, clamped to this tier's ceiling.
     * {@code effective_weight = min(max_weight, base_weight * runtime_multiplier)}.
     */
    public BigDecimal effectiveWeight(BigDecimal runtimeMultiplier) {
        Objects.requireNonNull(runtimeMultiplier, "runtimeMultiplier");
        BigDecimal scaled = baseWeight.multiply(runtimeMultiplier);
        return scaled.compareTo(maxWeight) > 0 ? maxWeight : scaled;
    }

    @Override
    public String toString() {
        return "WeightTier{" + code + ", base=" + baseWeight + ", max=" + maxWeight + '}';
    }
}
