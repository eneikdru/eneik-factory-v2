package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight input is not usable.
 *
 * <p>This is deliberately a checked-by-contract runtime exception with a stable
 * {@link Reason} code so callers can branch on the cause without parsing messages.
 */
public class InvalidWeightInputException extends RuntimeException {

    public enum Reason {
        MISSING_MULTIPLIER,
        NEGATIVE_MULTIPLIER,
        NON_FINITE_MULTIPLIER,
        MISSING_TIER
    }

    private final Reason reason;

    public InvalidWeightInputException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
