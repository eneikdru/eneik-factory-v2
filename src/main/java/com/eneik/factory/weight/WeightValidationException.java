package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective-weight inputs are missing or invalid.
 *
 * <p>Never swallowed: callers must surface this to the API boundary as a client error
 * and must not persist any value when it is thrown.
 */
public class WeightValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public WeightValidationException(String message) {
        super(message);
    }

    public WeightValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
