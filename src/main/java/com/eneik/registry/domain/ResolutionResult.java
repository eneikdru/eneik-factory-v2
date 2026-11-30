package com.eneik.registry.domain;

import java.util.Objects;
import java.util.Optional;

/**
 * Outcome of a registry lookup. Either a found entity or an explicit not-found
 * marker; never null and never an exception for an unknown coded id.
 */
public final class ResolutionResult {

    private final String requestedId;
    private final CodedEntity entity;

    private ResolutionResult(String requestedId, CodedEntity entity) {
        this.requestedId = Objects.requireNonNull(requestedId, "requestedId");
        this.entity = entity;
    }

    public static ResolutionResult found(String requestedId, CodedEntity entity) {
        return new ResolutionResult(requestedId, Objects.requireNonNull(entity, "entity"));
    }

    public static ResolutionResult notFound(String requestedId) {
        return new ResolutionResult(requestedId, null);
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
