package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight inputs are invalid.
 *
 * <p>This exception is the only sanctioned failure mode of
 * {@link EffectiveWeightCalculator}. Callers must not swallow it; they must
 * propagate it to the API boundary where it is mapped to a typed error
 * response, and no value may be persisted for a rejected computation.
 */
public class WeightValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public WeightValidationException(String message) {
        super(message);
    }
}
