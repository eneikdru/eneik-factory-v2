package com.eneik.factory.ontology;

/**
 * Coded validation error raised when a runtime multiplier is not a usable
 * finite number. The code is part of the contract: tests assert on it, so it
 * must never be reworded silently.
 */
public final class WeightValidationException extends RuntimeException {

    public static final String CODE_NULL_MULTIPLIER = "WEIGHT_MULTIPLIER_NULL";
    public static final String CODE_NAN_MULTIPLIER = "WEIGHT_MULTIPLIER_NAN";
    public static final String CODE_INFINITE_MULTIPLIER = "WEIGHT_MULTIPLIER_INFINITE";
    public static final String CODE_NEGATIVE_MULTIPLIER = "WEIGHT_MULTIPLIER_NEGATIVE";

    private final String code;

    public WeightValidationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
