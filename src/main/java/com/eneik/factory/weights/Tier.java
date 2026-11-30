package com.eneik.factory.weights;

import java.util.Optional;

/**
 * Rigid tier designator for the three-level weight system.
 *
 * <p>T3 (modern) has decisive priority over T2 (transitional) and T1 (classical floor).
 * The external code is the single fixed designator used across the API boundary.
 */
public enum Tier {

    T1("T1", 1.0, 1.5),
    T2("T2", 2.5, 4.0),
    T3("T3", 5.0, 8.0);

    private final String code;
    private final double baseWeight;
    private final double ceilingWeight;

    Tier(String code, double baseWeight, double ceilingWeight) {
        this.code = code;
        this.baseWeight = baseWeight;
        this.ceilingWeight = ceilingWeight;
    }

    public String code() {
        return code;
    }

    public double baseWeight() {
        return baseWeight;
    }

    public double ceilingWeight() {
        return ceilingWeight;
    }

    public static Optional<Tier> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (Tier tier : values()) {
            if (tier.code.equals(code)) {
                return Optional.of(tier);
            }
        }
        return Optional.empty();
    }
}
