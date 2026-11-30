package com.eneik.factory.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of a registry lookup: either a found coded view or a coded error
 * identifier. Never a thrown exception, never a stack trace, never file
 * content.
 */
public final class RegistryLookupResult {

    private final Object view;
    private final String errorCode;

    private RegistryLookupResult(Object view, String errorCode) {
        this.view = view;
        this.errorCode = errorCode;
    }

    public static RegistryLookupResult found(Object view) {
        return new RegistryLookupResult(Objects.requireNonNull(view, "view"), null);
    }

    public static RegistryLookupResult error(String errorCode) {
        return new RegistryLookupResult(null, Objects.requireNonNull(errorCode, "errorCode"));
    }

    public boolean isFound() {
        return errorCode == null;
    }

    public Optional<Object> view() {
        return Optional.ofNullable(view);
    }

    public Optional<String> errorCode() {
        return Optional.ofNullable(errorCode);
    }
}
