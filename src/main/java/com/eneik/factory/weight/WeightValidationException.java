package com.eneik.factory.weight;

/**
 * Deterministic coded error raised when a runtime multiplier is rejected.
 */
public class WeightValidationException extends RuntimeException {

    public enum Code {
        NON_NUMERIC_MULTIPLIER,
        NON_FINITE_MULTIPLIER,
        NEGATIVE_MULTIPLIER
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
