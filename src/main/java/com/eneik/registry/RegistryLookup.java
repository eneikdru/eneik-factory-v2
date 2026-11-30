package com.eneik.registry;

import java.util.Optional;

/**
 * Result of a registry lookup.
 *
 * <p>An unknown coded id is a normal, expected outcome — it is represented as
 * {@link #notFound(String)} rather than an exception or a null return, so
 * callers cannot accidentally dereference a missing entity.
 */
public final class RegistryLookup {

    private final String requestedId;
    private final CodedEntity entity;

    private RegistryLookup(String requestedId, CodedEntity entity) {
        this.requestedId = requestedId;
        this.entity = entity;
    }

    public static RegistryLookup found(CodedEntity entity) {
        return new RegistryLookup(entity.entityId(), entity);
    }

    public static RegistryLookup notFound(String requestedId) {
        return new RegistryLookup(requestedId, null);
    }

    public boolean isFound() {
        return entity != null;
    }

    public String requestedId() {
        return requestedId;
    }

    public Optional<CodedEntity> entity() {
        return Optional.ofNullable(entity);
    }
}
