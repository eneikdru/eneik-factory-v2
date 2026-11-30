package com.eneik.registry;

/**
 * Deterministic ingestion failure. The message names the offending entity code
 * only, never the surrounding data, so failures are stable and greppable.
 */
public final class RegistryValidationException extends RuntimeException {

    private final String entityCode;

    public RegistryValidationException(String entityCode, String reason) {
        super("invalid entity: " + entityCode + " (" + reason + ")");
        this.entityCode = entityCode;
    }

    public String entityCode() {
        return entityCode;
    }
}
