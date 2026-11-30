package com.example.registry;

/** Deterministic failure of the weight model. Messages name the offending code only. */
public class WeightModelException extends RuntimeException {

    public WeightModelException(String message) {
        super(message);
    }
}
