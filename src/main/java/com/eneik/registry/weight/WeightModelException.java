package com.eneik.registry.weight;

/**
 * Raised when the tier weight table or a registered entity's weight metadata is inconsistent.
 */
public class WeightModelException extends RuntimeException {

    public WeightModelException(String message) {
        super(message);
    }

    public WeightModelException(String message, Throwable cause) {
        super(message, cause);
    }
}
