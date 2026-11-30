package com.example.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * In-memory, code-only registry of ontology entities.
 *
 * <p>Invariants:
 * <ul>
 *   <li>every record is keyed by a unique ENT-xxx code;</li>
 *   <li>every record is bound to exactly one SLOT-xx;</li>
 *   <li>slot queries return members in stable, deterministic code order;</li>
 *   <li>re-ingesting the same catalogue yields an identical state (idempotent).</li>
 * </ul>
 */
public final class EntityRegistryService {

    private final Map<String, EntityRecord> byCode = new TreeMap<>();

    /**
     * Replaces the registry content with the supplied records.
     *
     * <p>Idempotent by construction: the previous state is discarded and the new
     * state is a pure function of the input, so a second run on the same file
     * produces an identical registry and never duplicates records.
     */
    public void replaceAll(List<EntityRecord> records) {
        Map<String, EntityRecord> next = new TreeMap<>();
        for (EntityRecord record : records) {
            EntityRecord previous = next.put(record.getCode(), record);
            if (previous != null) {
                throw new RegistryException(
                        RegistryError.DUPLICATE_CODE, record.getCode(), "duplicate in catalogue");
            }
        }
        byCode.clear();
        byCode.putAll(next);
    }

    public int size() {
        return byCode.size();
    }

    public EntityRecord get(String code) {
        return byCode.get(code);
    }

    /**
     * Returns the members of a slot, ordered by code.
     *
     * <p>The order is derived from the sorted code map, so it is stable across
     * runs and independent of catalogue file order.
     */
    public List<EntityRecord> bySlot(String slot) {
        List<EntityRecord> members = new ArrayList<>();
        for (EntityRecord record : byCode.values()) {
            if (record.getSlot().equals(slot)) {
                members.add(record);
            }
        }
        return Collections.unmodifiableList(members);
    }

    /**
     * Returns a snapshot of the registry keyed by code, in code order.
     */
    public Map<String, EntityRecord> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(byCode));
    }
}
