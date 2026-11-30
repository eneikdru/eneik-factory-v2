package com.eneik.factory.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of a registry lookup. A miss is represented explicitly instead of an
 * exception or a null dereference (BARCAN-TAG-02 deontic error handling).
 */
public final class EntityResolution {

    private final String requestedId;
    private final CodedEntity entity;

    private EntityResolution(String requestedId, CodedEntity entity) {
        this.requestedId = Objects.requireNonNull(requestedId, "requestedId");
        this.entity = entity;
    }

    public static EntityResolution found(String requestedId, CodedEntity entity) {
        return new EntityResolution(requestedId, Objects.requireNonNull(entity, "entity"));
    }

    public static EntityResolution notFound(String requestedId) {
        return new EntityResolution(requestedId, null);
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
