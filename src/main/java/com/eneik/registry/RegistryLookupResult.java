package com.eneik.registry;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of a registry lookup. Either a resolved {@link EntityRecord} or an
 * explicit not-found outcome for an unknown coded id.
 *
 * <p>An unknown coded id is a normal, expected outcome and is represented as a
 * not-found result rather than an exception or a null dereference.</p>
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
    public String toString() {
        return isFound()
                ? "RegistryLookupResult{requestedId=" + requestedId + ", record=" + record + '}'
                : "RegistryLookupResult{requestedId=" + requestedId + ", notFound}";
    }
}
