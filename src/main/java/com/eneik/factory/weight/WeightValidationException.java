package com.eneik.factory.weight;

/**
 * Deterministic coded error raised when a weight resolution input is rejected.
 *
 * <p>The {@link Code} enum is the rigid contract: consumers switch on the code, never on the
 * message text. Adding a new rejection reason requires a new enum constant, not a new string.
 */
public class WeightValidationException extends RuntimeException {

    /** Stable, machine-readable rejection codes. */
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
