package com.eneik.factory.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of a registry lookup. Either a found {@link CodedEntity} or a
 * not-found marker; never a thrown exception and never a null dereference.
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

    public Optional<CodedEntity> entity() {
        return Optional.ofNullable(entity);
    }
}
