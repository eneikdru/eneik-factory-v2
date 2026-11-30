package com.eneik.factory.weight;

import java.math.BigDecimal;

/**
 * Weight tier with a rigid base weight and a hard ceiling.
 *
 * <p>Rigid designation: the numeric constants below are the single source of
 * truth for tier weights across the whole system. No other class may redefine
 * them.
 */
public enum Tier {

    /** Modern entities: base 5.0, ceiling 8.0. */
    T3(new BigDecimal("5.0"), new BigDecimal("8.0")),

    /** Transitional layer: base 2.5, ceiling 4.0. */
    T2(new BigDecimal("2.5"), new BigDecimal("4.0")),

    /** Classical floor: base 1.0, hard ceiling 1.5. */
    T1(new BigDecimal("1.0"), new BigDecimal("1.5"));

    private final BigDecimal baseWeight;
    private final BigDecimal ceiling;

    Tier(BigDecimal baseWeight, BigDecimal ceiling) {
        this.baseWeight = baseWeight;
        this.ceiling = ceiling;
    }

    public BigDecimal baseWeight() {
        return baseWeight;
    }

    public BigDecimal ceiling() {
        return ceiling;
    }
}
