package com.example.registry;

/**
 * Deterministic ingestion failure. The message names only the entity code so
 * that the error is stable and free of incidental detail.
 */
public final class EntityIngestionException extends RuntimeException {

    private final String entityCode;

    public EntityIngestionException(String entityCode) {
        super(entityCode);
        this.entityCode = entityCode;
    }

    public String entityCode() {
        return entityCode;
    }
}
