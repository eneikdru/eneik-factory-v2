package com.eneik.factory.orchestration;

/**
 * The single shared effective_weight function.
 *
 * <p>This is the only place in the codebase where the effective weight of a candidate
 * work item is computed. Every ordering path must delegate here; a second formula is
 * forbidden by the acceptance criteria.</p>
 *
 * <p>Three tiers: T3 (base 5.0, ceiling 8.0), T2 (base 2.5, ceiling 4.0),
 * T1 (base 1.0, hard ceiling 1.5).</p>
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
     * @param tier one of {@code T1}, {@code T2}, {@code T3}
     * @param rawScore non-negative raw score
     * @return the effective weight, clamped to the tier ceiling
     */
    public static double of(String tier, double rawScore) {
        if (rawScore < 0.0) {
            throw new IllegalArgumentException("rawScore must be >= 0");
        }
        double base;
        double ceiling;
        switch (tier) {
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
