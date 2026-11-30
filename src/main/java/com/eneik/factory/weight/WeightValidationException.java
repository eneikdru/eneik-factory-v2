package com.eneik.factory.weight;

/**
 * Deterministic, coded rejection of an invalid effective-weight input.
 *
 * <p>Every rejection carries a stable {@link Code} so callers and tests can assert on
 * the failure reason without parsing free-form messages.
 */
public class WeightValidationException extends RuntimeException {

    /** Stable, machine-readable rejection codes. */
    public enum Code {
        NON_NUMERIC_INPUT,
        NON_FINITE_INPUT,
        NEGATIVE_INPUT,
        NON_FINITE_PRODUCT,
        MISSING_TIER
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
