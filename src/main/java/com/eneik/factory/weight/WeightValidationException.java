package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight input is not usable.
 *
 * <p>This is deliberately a checked-style, explicit signal: invalid input is
 * never silently clamped and never persisted.
 */
public class WeightValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String field;

    public WeightValidationException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
