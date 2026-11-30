package com.eneik.factory.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Immutable result of resolving a coded id against the {@link CodedEntityRegistry}.
 *
 * <p>A resolution is either found (carrying the coded entity) or not-found
 * (carrying the requested coded id, if any). It never exposes a real or
 * personal name field.
 */
public final class EntityResolution {

    private final String requestedCodedId;
    private final CodedEntity entity;

    private EntityResolution(String requestedCodedId, CodedEntity entity) {
        this.requestedCodedId = requestedCodedId;
        this.entity = entity;
    }

    public static EntityResolution found(CodedEntity entity) {
        Objects.requireNonNull(entity, "entity");
        return new EntityResolution(entity.codedId(), entity);
    }

    public static EntityResolution notFound(String requestedCodedId) {
        return new EntityResolution(requestedCodedId, null);
    }

    public boolean isFound() {
        return entity != null;
    }

    public String requestedCodedId() {
        return requestedCodedId;
    }

    public Optional<CodedEntity> entity() {
        return Optional.ofNullable(entity);
    }

    public String codedId() {
        return entity == null ? null : entity.codedId();
    }

    public String slot() {
        return entity == null ? null : entity.slot();
    }

    public Tier tier() {
        return entity == null ? null : entity.tier();
    }

    public double baseWeight() {
        return entity == null ? 0.0d : entity.baseWeight();
    }

    public double effectiveWeight() {
        return entity == null ? 0.0d : entity.effectiveWeight();
    }
}
