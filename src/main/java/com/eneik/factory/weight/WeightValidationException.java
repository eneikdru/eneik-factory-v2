package com.eneik.factory.weight;

/**
 * Deterministic coded error raised when the effective-weight resolver rejects its input.
 *
 * <p>The code is part of the API contract: callers branch on {@link Code}, never on the message.
 */
public class WeightValidationException extends RuntimeException {

    /** Stable, machine-readable rejection reasons. */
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
