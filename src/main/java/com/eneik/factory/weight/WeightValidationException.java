package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight input is invalid.
 *
 * <p>Thrown before any value is produced, so an invalid request never yields a
 * persisted or returned weight.
 */
public class WeightValidationException extends RuntimeException {

    private final String field;

    public WeightValidationException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
