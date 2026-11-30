package com.eneik.factory.weight;

/**
 * Deterministic coded error raised when the effective weight resolver rejects
 * its input.
 *
 * <p>Every rejection carries a stable {@link Code} so that callers and tests can
 * assert on the exact failure without parsing a message string.
 */
public class WeightValidationException extends RuntimeException {

    /** Stable, machine-readable rejection codes. */
    public enum Code {
        NULL_TIER,
        NULL_MULTIPLIER,
        NEGATIVE_MULTIPLIER,
        NON_NUMERIC_MULTIPLIER,
        NON_FINITE_MULTIPLIER
    }

    private final Code code;

    public WeightValidationException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public WeightValidationException(Code code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
