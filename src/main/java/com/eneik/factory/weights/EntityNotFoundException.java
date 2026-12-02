package com.eneik.factory.weights;

/**
 * Raised when a request names a coded entity that has no weight read model.
 *
 * <p>Contract: maps to a 404 with code {@code entity_not_found} at the API
 * boundary, per {@code docs/api/effective-weights.openapi.yaml}.</p>
 */
public class EntityNotFoundException extends RuntimeException {

    private final String entityId;

    public EntityNotFoundException(String entityId) {
        super("No weight read model for " + entityId);
        this.entityId = entityId;
    }

    public String entityId() {
        return entityId;
    }
}
