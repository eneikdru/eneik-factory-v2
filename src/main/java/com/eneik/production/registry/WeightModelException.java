package com.eneik.production.registry;

/** Deterministic failure raised when the weight model cannot be loaded. */
public class WeightModelException extends RuntimeException {

    public WeightModelException(String message) {
        super(message);
    }
}
