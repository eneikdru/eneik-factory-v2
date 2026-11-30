package com.eneik.registry;

/**
 * Deterministic validation failure for the weight model.
 *
 * <p>The message names the offending entity code only, never the surrounding
 * configuration, so that failures are stable and comparable across runs.
 */
public final class WeightModelValidationException extends RuntimeException {

    private final String entityCode;

    public WeightModelValidationException(String entityCode, String reason) {
        super("invalid weight metadata for entity '" + entityCode + "': " + reason);
        this.entityCode = entityCode;
    }

    public String entityCode() {
        return entityCode;
    }
}
