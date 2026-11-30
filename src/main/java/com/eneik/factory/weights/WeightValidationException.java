package com.eneik.factory.weights;

/**
 * Typed validation error raised when effective weight computation receives
 * invalid input. Nothing is persisted when this is thrown.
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
