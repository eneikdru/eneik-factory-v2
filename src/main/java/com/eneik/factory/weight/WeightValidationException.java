package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight inputs are missing or invalid.
 *
 * <p>Thrown instead of silently clamping bad input, so that no value derived from
 * an invalid request can be persisted.
 */
public class WeightValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public WeightValidationException(String message) {
        super(message);
    }
}
