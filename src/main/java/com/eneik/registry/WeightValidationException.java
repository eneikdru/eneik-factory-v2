package com.eneik.registry;

/**
 * Coded validation error raised when a runtime multiplier cannot be accepted.
 */
public final class WeightValidationException extends RuntimeException {

    public enum Code {
        MULTIPLIER_NULL,
        MULTIPLIER_NOT_A_NUMBER,
        MULTIPLIER_NEGATIVE,
        MULTIPLIER_NOT_FINITE
    }

    private final Code code;

    public WeightValidationException(Code code, String message) {
        super(code.name() + ": " + message);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
