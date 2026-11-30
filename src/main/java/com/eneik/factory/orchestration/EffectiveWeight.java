package com.eneik.factory.orchestration;

/**
 * The single shared effective-weight function used for candidate ordering.
 *
 * <p>RIGID-DESIGNATOR: this is the only place in the codebase where a candidate's ordering
 * weight is computed. Tier base weights and caps are fixed here; any other formula is a
 * defect by definition.
 *
 * <p>Tiers: T3 (modern) base 5.0, cap 8.0; T2 (transitional) base 2.5, cap 4.0;
 * T1 (classical floor) base 1.0, hard cap 1.5.
 */
public final class EffectiveWeight {

    public static final double T3_BASE = 5.0;
    public static final double T3_CAP = 8.0;
    public static final double T2_BASE = 2.5;
    public static final double T2_CAP = 4.0;
    public static final double T1_BASE = 1.0;
    public static final double T1_CAP = 1.5;

    private EffectiveWeight() {
    }

    /**
     * Computes the effective weight of a candidate.
     *
     * @param tier      one of "T1", "T2", "T3"
     * @param rawWeight the candidate's raw weight; negative values are clamped to the tier base
     * @return the effective weight, always within the tier's [base, cap] band
     */
    public static double of(String tier, double rawWeight) {
        double base;
        double cap;
        if ("T3".equals(tier)) {
            base = T3_BASE;
            cap = T3_CAP;
        } else if ("T2".equals(tier)) {
            base = T2_BASE;
            cap = T2_CAP;
        } else if ("T1".equals(tier)) {
            base = T1_BASE;
            cap = T1_CAP;
        } else {
            throw new IllegalArgumentException("unknown tier: " + tier);
        }
        double value = rawWeight < base ? base : rawWeight;
        return value > cap ? cap : value;
    }
}
