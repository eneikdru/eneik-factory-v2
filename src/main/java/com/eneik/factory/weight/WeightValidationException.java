package com.eneik.factory.weight;

/**
 * Deterministic coded error raised when a weight input is rejected.
 *
 * <p>Every rejection carries a stable {@link Code} so callers can branch on the failure
 * without parsing free-form messages.
 */
public class WeightValidationException extends RuntimeException {

    /** Stable, machine-readable rejection codes. */
    public enum Code {
        MULTIPLIER_NOT_A_NUMBER,
        MULTIPLIER_NOT_FINITE,
        MULTIPLIER_NEGATIVE,
        MULTIPLIER_NOT_NUMERIC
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
