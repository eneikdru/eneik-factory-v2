package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight input is invalid.
 *
 * <p>This exception is the only rejection channel for the weight calculator.
 * Callers must not swallow it; it signals that no value was computed and
 * therefore nothing may be persisted.
 */
public class WeightValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates a validation error with the given message.
     *
     * @param message human-readable description of the invalid input
     */
    public WeightValidationException(String message) {
        super(message);
    }
}
