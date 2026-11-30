package com.eneik.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of a registry lookup. Either a found record or an explicit not-found outcome.
 *
 * <p>An unknown coded id is a normal outcome, not an error: callers receive a not-found result
 * instead of an exception or a null dereference.
 */
public final class RegistryLookupResult {

    private final String requestedId;
    private final EntityRecord record;

    private RegistryLookupResult(String requestedId, EntityRecord record) {
        this.requestedId = Objects.requireNonNull(requestedId, "requestedId");
        this.record = record;
    }

    public static RegistryLookupResult found(String requestedId, EntityRecord record) {
        return new RegistryLookupResult(requestedId, Objects.requireNonNull(record, "record"));
    }

    public static RegistryLookupResult notFound(String requestedId) {
        return new RegistryLookupResult(requestedId, null);
    }

    public String requestedId() {
        return requestedId;
    }

    public boolean isFound() {
        return record != null;
    }

    public Optional<EntityRecord> record() {
        return Optional.ofNullable(record);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof RegistryLookupResult)) {
            return false;
        }
        RegistryLookupResult that = (RegistryLookupResult) other;
        return requestedId.equals(that.requestedId) && Objects.equals(record, that.record);
    }

    @Override
    public int hashCode() {
        return Objects.hash(requestedId, record);
    }

    @Override
    public String toString() {
        return "RegistryLookupResult{requestedId='" + requestedId + "', found=" + isFound() + '}';
    }
}
