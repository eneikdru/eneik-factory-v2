package com.eneik.factory.weight;

/**
 * Typed validation error for effective-weight computation.
 *
 * <p>Thrown instead of silently clamping or defaulting an invalid input, so a
 * caller can never persist a value derived from a missing or negative
 * multiplier.
 */
public class WeightValidationException extends RuntimeException {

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
