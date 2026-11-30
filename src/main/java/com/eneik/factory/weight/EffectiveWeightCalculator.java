package com.eneik.factory.weight;

/**
 * The single canonical calculator of effective weight.
 *
 * <p>Every code path that needs an effective weight must go through {@link #compute(Tier, Double)}.
 * The calculator is pure: it holds no state, reads no clock, uses no randomness and persists
 * nothing. The same inputs therefore always produce a bit-identical result.
 *
 * <p>Computation order is fixed: validate, multiply, then clamp to the tier ceiling. Clamping
 * happens after multiplication so that no multiplier — however large — can lift an entity above
 * its tier ceiling.
 */
public final class EffectiveWeightCalculator {

    /**
     * Computes the effective weight of an entity.
     *
     * @param tier       the entity's tier; must not be {@code null}
     * @param multiplier the entity's multiplier; must be finite and strictly positive
     * @return {@code min(tier.baseWeight() * multiplier, tier.ceiling())}
     * @throws WeightValidationException if the tier is missing or the multiplier is missing,
     *                                   non-positive or non-finite
     */
    public double compute(Tier tier, Double multiplier) throws WeightValidationException {
        if (tier == null) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.MISSING_TIER,
                    "tier must not be null");
        }
        if (multiplier == null) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.MISSING_MULTIPLIER,
                    "multiplier must not be null for tier " + tier.name());
        }
        double raw = multiplier.doubleValue();
        if (Double.isNaN(raw) || Double.isInfinite(raw)) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.NON_FINITE_MULTIPLIER,
                    "multiplier must be finite for tier " + tier.name() + " but was " + raw);
        }
        if (raw <= 0.0d) {
            throw new WeightValidationException(
                    WeightValidationException.Reason.NON_POSITIVE_MULTIPLIER,
                    "multiplier must be strictly positive for tier " + tier.name()
                            + " but was " + raw);
        }
        double scaled = tier.baseWeight() * raw;
        double ceiling = tier.ceiling();
        return scaled < ceiling ? scaled : ceiling;
    }
}
