package com.eneik.factory.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of a registry lookup.
 *
 * <p>Unknown coded ids yield {@link #notFound(String)} rather than an exception
 * or a null dereference (BARCAN-TAG-02 deontic error classification).
 */
public final class RegistryLookup {

    private final String requestedId;
    private final CodedEntity entity;

    private RegistryLookup(String requestedId, CodedEntity entity) {
        this.requestedId = Objects.requireNonNull(requestedId, "requestedId");
        this.entity = entity;
    }

    public static RegistryLookup found(CodedEntity entity) {
        Objects.requireNonNull(entity, "entity");
        return new RegistryLookup(entity.id(), entity);
    }

    public static RegistryLookup notFound(String requestedId) {
        return new RegistryLookup(requestedId, null);
    }

    public String requestedId() {
        return requestedId;
    }

    public boolean isFound() {
        return entity != null;
    }

    public Optional<CodedEntity> entity() {
        return Optional.ofNullable(entity);
    }
}
