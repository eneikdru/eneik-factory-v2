package com.eneik.factory.v2.orchestration;

/**
 * The single, shared effective_weight function of the system.
 *
 * <p>There must be exactly one formula for candidate ordering. Any other module
 * that needs to rank candidates must call this class; duplicating the formula
 * elsewhere is a defect (BARCAN-TAG-02, anti-omonymy / rigid designation).
 *
 * <p>Formula: {@code effective = clamp(base + bonus, base, ceiling)} where the
 * bonus is the candidate's declared quality bonus. The clamp guarantees the
 * tier ceilings are hard: T1 can never exceed 1.5, T2 never 4.0, T3 never 8.0.
 */
public final class EffectiveWeight {

    private EffectiveWeight() {
    }

    /**
     * Base weight of a tier.
     *
     * @param tier the tier, never {@code null}
     * @return the base weight of the tier
     */
    public static double base(Tier tier) {
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        switch (tier) {
            case T3:
                return 5.0d;
            case T2:
                return 2.5d;
            case T1:
                return 1.0d;
            default:
                throw new IllegalArgumentException("unknown tier: " + tier);
        }
    }

    /**
     * Hard ceiling of a tier.
     *
     * @param tier the tier, never {@code null}
     * @return the ceiling weight of the tier
     */
    public static double ceiling(Tier tier) {
        if (tier == null) {
            throw new IllegalArgumentException("tier must not be null");
        }
        switch (tier) {
            case T3:
                return 8.0d;
            case T2:
                return 4.0d;
            case T1:
                return 1.5d;
            default:
                throw new IllegalArgumentException("unknown tier: " + tier);
        }
    }

    /**
     * Computes the effective weight of a candidate.
     *
     * @param tier  the tier of the candidate, never {@code null}
     * @param bonus the declared quality bonus, must be finite and non-negative
     * @return the effective weight, clamped into {@code [base, ceiling]}
     */
    public static double of(Tier tier, double bonus) {
        if (!Double.isFinite(bonus) || bonus < 0.0d) {
            throw new IllegalArgumentException("bonus must be finite and non-negative: " + bonus);
        }
        double base = base(tier);
        double ceiling = ceiling(tier);
        double raw = base + bonus;
        if (raw > ceiling) {
            return ceiling;
        }
        if (raw < base) {
            return base;
        }
        return raw;
    }
}
