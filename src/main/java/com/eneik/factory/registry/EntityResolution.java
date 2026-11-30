package com.eneik.factory.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of a registry lookup.
 *
 * <p>An unknown coded id is a normal, expected outcome and is represented as a not-found
 * result rather than an exception or a {@code null} dereference (BARCAN-TAG-02 deontic
 * error classification: no silent swallow, no null propagation).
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

    @Override
    public String toString() {
        return isFound()
                ? "EntityResolution{found=" + requestedId + "}"
                : "EntityResolution{notFound=" + requestedId + "}";
    }
}
