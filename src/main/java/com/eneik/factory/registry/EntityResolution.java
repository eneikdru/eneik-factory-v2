package com.eneik.factory.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of a registry lookup.
 *
 * <p>A lookup either resolves to a {@link CodedEntity} or reports not-found. It never
 * throws for an unknown id and never returns a bare null, so callers cannot hit a
 * null dereference on a miss.
 */
public final class EntityResolution {

    private final CodedEntity entity;

    private EntityResolution(CodedEntity entity) {
        this.entity = entity;
    }

    public static EntityResolution found(CodedEntity entity) {
        return new EntityResolution(Objects.requireNonNull(entity, "entity"));
    }

    public static EntityResolution notFound() {
        return new EntityResolution(null);
    }

    public boolean isFound() {
        return entity != null;
    }

    /**
     * @return the resolved entity, or empty when the id was not found.
     */
    public Optional<CodedEntity> entity() {
        return Optional.ofNullable(entity);
    }
}
