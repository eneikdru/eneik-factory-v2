package com.eneik.factory.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of a registry lookup. Either a found entity or an explicit not-found outcome.
 *
 * <p>Unknown identifiers never throw and never yield a null dereference: callers must branch on
 * {@link #isFound()} or use {@link #entity()} which returns an {@link Optional}.
 */
public final class Resolution {

    private final String requestedCode;
    private final CodedEntity entity;

    private Resolution(String requestedCode, CodedEntity entity) {
        this.requestedCode = Objects.requireNonNull(requestedCode, "requestedCode");
        this.entity = entity;
    }

    public static Resolution found(String requestedCode, CodedEntity entity) {
        return new Resolution(requestedCode, Objects.requireNonNull(entity, "entity"));
    }

    public static Resolution notFound(String requestedCode) {
        return new Resolution(requestedCode, null);
    }

    public boolean isFound() {
        return entity != null;
    }

    public String requestedCode() {
        return requestedCode;
    }

    public Optional<CodedEntity> entity() {
        return Optional.ofNullable(entity);
    }

    @Override
    public String toString() {
        return isFound()
                ? "Resolution{found, code=" + requestedCode + '}'
                : "Resolution{notFound, code=" + requestedCode + '}';
    }
}
