package com.eneik.factory.weight;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * The single canonical calculator of effective weight.
 *
 * <p>Contract:
 * <ul>
 *   <li>{@code effective = min(tier.baseWeight * multiplier, tier.ceiling)}</li>
 *   <li>The result is never greater than the tier ceiling, for any multiplier.</li>
 *   <li>A missing tier, a missing multiplier or a negative multiplier raises
 *       {@link InvalidWeightInputException}; no value is returned.</li>
 *   <li>The computation is pure and deterministic: identical inputs produce
 *       bit-identical results, because all arithmetic is exact decimal arithmetic
 *       with a fixed {@link MathContext} and no binary floating point is involved.</li>
 * </ul>
 *
 * <p>This class is stateless and thread-safe.
 */
public final class EffectiveWeightCalculator {

    /**
     * Precision used for the multiplication. 34 significant digits is the decimal128
     * precision; it is far wider than any realistic base/multiplier pair, so the
     * multiplication of the declared tier bases by any finite decimal multiplier is
     * exact, and the subsequent clamp is a plain comparison.
     */
    private static final MathContext MULTIPLICATION_CONTEXT =
            new MathContext(34, RoundingMode.HALF_EVEN);

    /**
     * Computes the effective weight of an entity.
     *
     * @param tier       the tier of the entity; must not be {@code null}
     * @param multiplier the multiplier applied to the tier base weight; must not be
     *                   {@code null} and must not be negative
     * @return the effective weight, clamped to the tier ceiling
     * @throws InvalidWeightInputException if the tier is missing, or the multiplier is
     *                                     missing or negative
     */
    public BigDecimal compute(Tier tier, BigDecimal multiplier) {
        if (tier == null) {
            throw new InvalidWeightInputException("tier", "must not be null");
        }
        if (multiplier == null) {
            throw new InvalidWeightInputException("multiplier", "must not be null");
        }
        if (multiplier.signum() < 0) {
            throw new InvalidWeightInputException("multiplier", "must not be negative");
        }

        BigDecimal raw = tier.baseWeight().multiply(multiplier, MULTIPLICATION_CONTEXT);
        BigDecimal ceiling = tier.ceiling();

        // The clamp lives in the same method that produces the value, so every caller
        // necessarily passes through it. There is no second, unclamped code path.
        if (raw.compareTo(ceiling) > 0) {
            return ceiling;
        }
        return raw;
    }

    /**
     * Convenience overload accepting the multiplier as a decimal string, so callers
     * that receive the value from a JSON boundary do not have to guess a numeric type.
     *
     * @param tier             the tier of the entity; must not be {@code null}
     * @param multiplierAsText the multiplier as a decimal string; must not be
     *                         {@code null}, blank, or unparseable
     * @return the effective weight, clamped to the tier ceiling
     * @throws InvalidWeightInputException if the tier is missing, or the multiplier is
     *                                     missing, blank, unparseable or negative
     */
    public BigDecimal compute(Tier tier, String multiplierAsText) {
        if (multiplierAsText == null) {
            throw new InvalidWeightInputException("multiplier", "must not be null");
        }
        String trimmed = multiplierAsText.trim();
        if (trimmed.isEmpty()) {
            throw new InvalidWeightInputException("multiplier", "must not be blank");
        }
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(trimmed);
        } catch (NumberFormatException ex) {
            throw new InvalidWeightInputException("multiplier", "must be a decimal number");
        }
        return compute(tier, parsed);
    }

    /**
     * Returns the ceiling of the given tier. Exposed so that callers can assert the
     * invariant without duplicating the ceiling constants.
     *
     * @param tier the tier; must not be {@code null}
     * @return the hard ceiling of the tier
     */
    public BigDecimal ceilingOf(Tier tier) {
        return Objects.requireNonNull(tier, "tier").ceiling();
    }
}
