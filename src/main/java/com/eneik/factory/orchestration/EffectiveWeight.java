package com.eneik.factory.orchestration;

/**
 * The single shared effective_weight function. No second weighting formula may exist.
 *
 * <p>T3: base 5.0, ceiling 8.0. T2: base 2.5, ceiling 4.0. T1: base 1.0, hard ceiling 1.5.</p>
 */
public final class EffectiveWeight {

    public static final double T3_BASE = 5.0;
    public static final double T3_CEILING = 8.0;
    public static final double T2_BASE = 2.5;
    public static final double T2_CEILING = 4.0;
    public static final double T1_BASE = 1.0;
    public static final double T1_CEILING = 1.5;

    private EffectiveWeight() {
    }

    /**
     * Computes the effective weight for a tier and a raw score.
     *
     * @param tier one of T1, T2, T3 (case-insensitive)
     * @param rawScore non-negative raw score
     * @return base weight plus the raw score, clamped to the tier ceiling
     */
    public static double of(String tier, double rawScore) {
        if (rawScore < 0.0) {
            throw new IllegalArgumentException("rawScore must be >= 0");
        }
        String normalized = tier == null ? "" : tier.trim().toUpperCase();
        double base;
        double ceiling;
        switch (normalized) {
            case "T3":
                base = T3_BASE;
                ceiling = T3_CEILING;
                break;
            case "T2":
                base = T2_BASE;
                ceiling = T2_CEILING;
                break;
            case "T1":
                base = T1_BASE;
                ceiling = T1_CEILING;
                break;
            default:
                throw new IllegalArgumentException("Unknown tier: " + tier);
        }
        return Math.min(base + rawScore, ceiling);
    }
}
