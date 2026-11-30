package com.eneik.factory.registry;

/**
 * Coded validation error raised when a runtime multiplier cannot be resolved
 * into a legal effective weight.
 */
public final class WeightValidationException extends RuntimeException {

    public enum Code {
        NULL_MULTIPLIER,
        NEGATIVE_MULTIPLIER,
        NON_FINITE_MULTIPLIER,
        NON_FINITE_RESULT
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
