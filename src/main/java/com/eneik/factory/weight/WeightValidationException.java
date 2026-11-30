package com.eneik.factory.weight;

/**
 * Deterministic coded error raised when a weight resolution input is invalid.
 *
 * <p>The {@link Code} enum is the rigid designator of the failure mode: consumers may
 * branch on it without parsing free-form messages.
 */
public class WeightValidationException extends RuntimeException {

    /** Stable, machine-readable failure codes. */
    public enum Code {
        MULTIPLIER_NOT_A_NUMBER,
        MULTIPLIER_NOT_FINITE,
        MULTIPLIER_NEGATIVE
    }

    private final Code code;

    public WeightValidationException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
