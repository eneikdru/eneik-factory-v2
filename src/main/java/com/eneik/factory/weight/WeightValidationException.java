package com.eneik.factory.weight;

/**
 * Typed validation error raised when effective weight input is rejected.
 *
 * <p>Thrown instead of silently substituting a default, so that no value is
 * persisted for an invalid request.
 */
public class WeightValidationException extends RuntimeException {

    private final WeightValidationError error;

    public WeightValidationException(WeightValidationError error, String message) {
        super(message);
        this.error = error;
    }

    public WeightValidationError error() {
        return error;
    }
}
