package com.eneik.registry;

/** Deterministic ingestion failure naming the offending entity code only. */
public class RegistryValidationException extends RuntimeException {

    private final String entityCode;

    public RegistryValidationException(String entityCode, String reason) {
        super("entity " + entityCode + ": " + reason);
        this.entityCode = entityCode;
    }

    public String entityCode() {
        return entityCode;
    }
}
