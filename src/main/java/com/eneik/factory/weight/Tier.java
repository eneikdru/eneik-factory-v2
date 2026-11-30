package com.eneik.factory.weight;

import java.math.BigDecimal;

/**
 * Weight tier of an entity.
 *
 * <p>Each tier fixes two rigid values: the base weight and the hard ceiling that no
 * computation may exceed. The ceiling is a property of the tier itself, not of any
 * caller, so a tier cannot escape its ceiling through any code path.
 */
public enum Tier {

    /** Base classical floor: base 1.0, hard ceiling 1.5. */
    T1(new BigDecimal("1.0"), new BigDecimal("1.5")),

    /** Transitional layer: base 2.5, ceiling 4.0. */
    T2(new BigDecimal("2.5"), new BigDecimal("4.0")),

    /** Modern entities: base 5.0, ceiling 8.0. */
    T3(new BigDecimal("5.0"), new BigDecimal("8.0"));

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
