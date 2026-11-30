package com.eneik.factory.registry;

/**
 * Resolves the effective weight of a registry entity:
 *
 * <pre>effective_weight = min(max_weight, base_weight * runtime_multiplier)</pre>
 *
 * The tier hard ceiling is applied as a second, non-negotiable clamp so that
 * T1 can never exceed 1.5 even if the ontology file is misconfigured.
 *
 * Subtraction-first: this is the single place where a weight is computed.
 * Consumers must read the resolved value and never recompute it.
 */
public final class WeightResolver {

    public double resolve(RegistryEntity entity, Double runtimeMultiplier) {
        if (runtimeMultiplier == null) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NULL_MULTIPLIER,
                    "runtime_multiplier must not be null");
        }
        double multiplier = runtimeMultiplier;
        if (Double.isNaN(multiplier) || Double.isInfinite(multiplier)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NON_FINITE_MULTIPLIER,
                    "runtime_multiplier must be finite, got " + multiplier);
        }
        if (multiplier < 0.0) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NEGATIVE_MULTIPLIER,
                    "runtime_multiplier must be >= 0, got " + multiplier);
        }

        double raw = entity.baseWeight() * multiplier;
        if (Double.isNaN(raw) || Double.isInfinite(raw)) {
            throw new WeightValidationException(
                    WeightValidationException.Code.NON_FINITE_RESULT,
                    "effective weight overflowed for multiplier " + multiplier);
        }

        double capped = Math.min(entity.maxWeight(), raw);
        double ceiling = entity.tier().hardCeiling();
        return Math.min(ceiling, capped);
    }
}
