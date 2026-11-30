package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight inputs are invalid.
 * Thrown before any value is persisted.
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
