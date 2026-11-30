package com.eneik.factory.weight;

import java.math.BigDecimal;

/**
 * Entity tier with its base weight and maximum weight.
 *
 * <p>Ordering invariant: T3 &gt; T2 &gt; T1 for equal multipliers. The base and
 * max weights below are the single source of truth for the resolver.
 */
public enum Tier {

    T3(new BigDecimal("5.0"), new BigDecimal("8.0")),
    T2(new BigDecimal("2.5"), new BigDecimal("4.0")),
    T1(new BigDecimal("1.0"), new BigDecimal("1.5"));

    private final BigDecimal baseWeight;
    private final BigDecimal maxWeight;

    Tier(BigDecimal baseWeight, BigDecimal maxWeight) {
        this.baseWeight = baseWeight;
        this.maxWeight = maxWeight;
    }

    public BigDecimal baseWeight() {
        return baseWeight;
    }

    public BigDecimal maxWeight() {
        return maxWeight;
    }
}
