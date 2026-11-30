package com.example.registry;

/**
 * Deterministic startup failure for an invalid weight model.
 *
 * <p>The message names the offending entity code only, so operators can locate the
 * bad row without the exception leaking tier numbers or configuration internals.
 */
public class WeightModelValidationException extends RuntimeException {

    private final String entityCode;

    public WeightModelValidationException(String entityCode, String reason) {
        super("invalid weight model for entity " + entityCode + ": " + reason);
        this.entityCode = entityCode;
    }

    public String entityCode() {
        return entityCode;
    }
}
