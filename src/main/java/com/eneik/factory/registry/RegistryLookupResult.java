package com.eneik.factory.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of a code lookup. Either a found {@link CodedEntity} or a coded error
 * identifier. Carries no real-name field by construction.
 */
public final class RegistryLookupResult {

    private final CodedEntity entity;
    private final String errorCode;

    private RegistryLookupResult(CodedEntity entity, String errorCode) {
        this.entity = entity;
        this.errorCode = errorCode;
    }

    public static RegistryLookupResult found(CodedEntity entity) {
        return new RegistryLookupResult(Objects.requireNonNull(entity, "entity"), null);
    }

    public static RegistryLookupResult error(String errorCode) {
        return new RegistryLookupResult(null, Objects.requireNonNull(errorCode, "errorCode"));
    }

    public boolean isFound() {
        return entity != null;
    }

    public Optional<CodedEntity> entity() {
        return Optional.ofNullable(entity);
    }

    public Optional<String> errorCode() {
        return Optional.ofNullable(errorCode);
    }
}
