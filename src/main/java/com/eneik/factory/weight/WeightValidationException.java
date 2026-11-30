package com.eneik.factory.weight;

/**
 * Typed validation failure raised when effective-weight computation is requested with input that
 * cannot produce a meaningful weight.
 *
 * <p>This is a checked exception on purpose: a caller cannot silently ignore an invalid
 * multiplier and persist a value derived from it.
 */
public class WeightValidationException extends Exception {

    private static final long serialVersionUID = 1L;

    /** Machine-readable reason code for the failure. */
    public enum Reason {
        /** Multiplier was absent ({@code null}). */
        MISSING_MULTIPLIER,
        /** Multiplier was zero or negative. */
        NON_POSITIVE_MULTIPLIER,
        /** Multiplier was NaN or infinite. */
        NON_FINITE_MULTIPLIER,
        /** Tier was absent ({@code null}). */
        MISSING_TIER
    }

    private final Reason reason;

    public WeightValidationException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    /** The machine-readable reason for this failure. */
    public Reason reason() {
        return reason;
    }
}
