package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight computation is requested with
 * invalid input (for example a negative or missing multiplier).
 *
 * <p>This is a checked exception on purpose: callers must handle it explicitly and
 * must not persist any value when it is thrown.
 */
public class WeightValidationException extends Exception {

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
