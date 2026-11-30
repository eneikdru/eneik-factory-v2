package com.eneik.factory.weight;

import java.math.BigDecimal;

/**
 * Weight tier with a rigid, non-negotiable ceiling.
 *
 * <p>The ceiling is part of the tier's identity: a T1 entity can never exceed 1.5,
 * a T2 entity can never exceed 4.0, and a T3 entity can never exceed 8.0,
 * regardless of the multiplier supplied by any caller.
 */
public enum Tier {

    T1(new BigDecimal("1.0"), new BigDecimal("1.5")),
    T2(new BigDecimal("2.5"), new BigDecimal("4.0")),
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
