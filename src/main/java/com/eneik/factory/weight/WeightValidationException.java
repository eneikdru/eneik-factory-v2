package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight inputs are missing or
 * invalid. Raised before any value is produced, so no value is persisted.
 */
public class WeightValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public WeightValidationException(String message) {
        super(message);
    }
}
