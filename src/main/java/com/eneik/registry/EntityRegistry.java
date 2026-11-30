package com.eneik.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry resolving coded entity identifiers to their slot, tier and weights.
 *
 * <p>Lookup is keyed only by coded identifiers ({@code ENT-001..ENT-086}). An
 * unknown identifier yields {@link Optional#empty()} rather than an exception or
 * a null dereference. The backing map is copied into an unmodifiable snapshot at
 * construction time, so concurrent readers always observe identical immutable
 * results.
 */
public final class EntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private final Map<String, CodedEntity> byId;

    public EntityRegistry(Map<String, CodedEntity> source) {
        Objects.requireNonNull(source, "source");
        Map<String, CodedEntity> copy = new LinkedHashMap<>();
        for (Map.Entry<String, CodedEntity> entry : source.entrySet()) {
            CodedEntity entity = Objects.requireNonNull(entry.getValue(), "entity for " + entry.getKey());
            if (!entity.entityId().equals(entry.getKey())) {
                throw new IllegalArgumentException(
                        "registry key " + entry.getKey() + " does not match entity id " + entity.entityId());
            }
            copy.put(entry.getKey(), entity);
        }
        this.byId = Collections.unmodifiableMap(copy);
    }

    /**
     * Resolves a coded identifier.
     *
     * @param entityId coded identifier such as {@code ENT-042}
     * @return the immutable entity, or empty when the identifier is unknown
     */
    public Optional<CodedEntity> resolve(String entityId) {
        if (entityId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byId.get(entityId));
    }

    /** All resolvable coded identifiers, in ascending order. */
    public Set<String> entityIds() {
        return Collections.unmodifiableSet(new TreeSet<>(byId.keySet()));
    }

    public int size() {
        return byId.size();
    }

    /** Formats the canonical coded identifier for a 1-based entity number. */
    public static String formatEntityId(int number) {
        if (number < 1 || number > ENTITY_COUNT) {
            throw new IllegalArgumentException("entity number out of range: " + number);
        }
        return String.format("ENT-%03d", number);
    }

    /** Formats the canonical coded slot identifier for a 0-based slot number. */
    public static String formatSlotId(int number) {
        if (number < 0 || number >= SLOT_COUNT) {
            throw new IllegalArgumentException("slot number out of range: " + number);
        }
        return String.format("SLOT-%02d", number);
    }
}
