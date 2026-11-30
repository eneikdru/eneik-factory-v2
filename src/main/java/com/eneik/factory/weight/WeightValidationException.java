package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight computation is requested with invalid input.
 *
 * <p>This exception is the only failure channel of {@link EffectiveWeightCalculator}: invalid input
 * never yields a value, so nothing invalid can be persisted by a caller.
 */
public class WeightValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Machine-readable reason code, stable across releases. */
    public enum Reason {
        MISSING_MULTIPLIER,
        NEGATIVE_MULTIPLIER,
        NON_FINITE_MULTIPLIER,
        MISSING_TIER
    }

    private final Reason reason;

    public WeightValidationException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
