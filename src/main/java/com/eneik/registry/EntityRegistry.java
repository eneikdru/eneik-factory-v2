package com.eneik.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry resolving coded entity identifiers to immutable records.
 *
 * <p>Lookup is keyed only by coded identifiers ({@code ENT-001..ENT-086}). The
 * registry is populated once at construction and is thereafter read-only, so
 * concurrent readers always observe identical immutable results.</p>
 */
public final class EntityRegistry {

    private final Map<String, EntityRecord> records;

    public EntityRegistry(Map<String, EntityRecord> records) {
        Objects.requireNonNull(records, "records");
        Map<String, EntityRecord> copy = new LinkedHashMap<>();
        for (Map.Entry<String, EntityRecord> entry : records.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "record key");
            EntityRecord value = Objects.requireNonNull(entry.getValue(), "record value");
            if (!key.equals(value.codedId())) {
                throw new IllegalArgumentException(
                        "registry key '" + key + "' does not match record codedId '" + value.codedId() + "'");
            }
            copy.put(key, value);
        }
        this.records = Collections.unmodifiableMap(copy);
    }

    /**
     * Resolve a coded id. Unknown ids yield a not-found result; this method never
     * throws for an unknown id and never returns {@code null}.
     */
    public RegistryLookupResult lookup(String codedId) {
        if (codedId == null) {
            return RegistryLookupResult.notFound("null");
        }
        EntityRecord record = records.get(codedId);
        return record == null
                ? RegistryLookupResult.notFound(codedId)
                : RegistryLookupResult.found(codedId, record);
    }

    /** All resolvable coded ids, in ascending order. */
    public Set<String> codedIds() {
        return Collections.unmodifiableSet(new TreeSet<>(records.keySet()));
    }

    public int size() {
        return records.size();
    }
}
