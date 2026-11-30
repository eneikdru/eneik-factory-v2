package com.eneik.factory.weight;

/**
 * Deterministic coded error raised when a runtime multiplier is rejected.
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
