package com.eneik.factory.weight;

/**
 * Typed validation error raised when a multiplier is missing, negative or not
 * finite. Callers must not persist any value when this exception is thrown.
 */
public class InvalidMultiplierException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final Double rejectedMultiplier;

    public InvalidMultiplierException(String message, Double rejectedMultiplier) {
        super(message);
        this.rejectedMultiplier = rejectedMultiplier;
    }

    /**
     * The rejected multiplier value, or {@code null} when it was missing.
     */
    public Double rejectedMultiplier() {
        return rejectedMultiplier;
    }
}
