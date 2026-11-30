package com.eneik.production.registry;

import java.math.BigDecimal;

/**
 * Single source of truth for the tiered weight model.
 *
 * <p>T3 outranks T2 outranks T1 as a stored fact, not an assumption repeated
 * across code. The numeric constants below are the only place in the codebase
 * where tier base/max weights are declared.
 */
public enum WeightTier {

    T1("T1", new BigDecimal("1.0"), new BigDecimal("1.5")),
    T2("T2", new BigDecimal("2.5"), new BigDecimal("4.0")),
    T3("T3", new BigDecimal("5.0"), new BigDecimal("8.0"));

    private final String code;
    private final BigDecimal baseWeight;
    private final BigDecimal maxWeight;

    WeightTier(String code, BigDecimal baseWeight, BigDecimal maxWeight) {
        this.code = code;
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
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
     * Resolves a tier from its textual code. Returns {@code null} when the code
     * is unknown so callers can raise a deterministic, entity-scoped error.
     */
    public static WeightTier fromCode(String code) {
        if (code == null) {
            return null;
        }
        for (WeightTier tier : values()) {
            if (tier.code.equals(code)) {
                return tier;
            }
        }
        return null;
    }

    /**
     * Validates that the declared tier table still matches the contractual
     * values. A configuration contradicting these values fails at startup.
     */
    public static void validateContract() {
        assertTier(WeightTier.T3, "5.0", "8.0");
        assertTier(WeightTier.T2, "2.5", "4.0");
        assertTier(WeightTier.T1, "1.0", "1.5");
    }

    private static void assertTier(WeightTier tier, String expectedBase, String expectedMax) {
        if (tier.baseWeight.compareTo(new BigDecimal(expectedBase)) != 0
                || tier.maxWeight.compareTo(new BigDecimal(expectedMax)) != 0) {
            throw new IllegalStateException(
                    "Tier weight contract violated for " + tier.code
                            + ": expected base=" + expectedBase + " max=" + expectedMax
                            + " but found base=" + tier.baseWeight + " max=" + tier.maxWeight);
        }
    }
}
