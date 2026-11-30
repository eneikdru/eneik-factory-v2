package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight inputs are invalid.
 *
 * <p>Thrown before any value is produced, so callers can never persist a
 * partially computed weight.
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
