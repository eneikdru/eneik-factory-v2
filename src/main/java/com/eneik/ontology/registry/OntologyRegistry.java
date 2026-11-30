package com.eneik.ontology.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Immutable registry of ontology entities, keyed by code.
 *
 * <p>Determinism: members of a slot are returned sorted by code, so repeated
 * queries and repeated ingestion produce byte-identical ordering.
 */
public final class OntologyRegistry {

    private final Map<String, OntologyEntity> byCode;
    private final Map<String, List<OntologyEntity>> bySlot;

    OntologyRegistry(List<OntologyEntity> entities) {
        Map<String, OntologyEntity> codeIndex = new LinkedHashMap<>();
        Map<String, List<OntologyEntity>> slotIndex = new TreeMap<>();
        for (OntologyEntity entity : entities) {
            codeIndex.put(entity.code(), entity);
            slotIndex.computeIfAbsent(entity.slot(), key -> new ArrayList<>()).add(entity);
        }
        for (List<OntologyEntity> members : slotIndex.values()) {
            members.sort((left, right) -> left.code().compareTo(right.code()));
        }
        this.byCode = Collections.unmodifiableMap(codeIndex);
        Map<String, List<OntologyEntity>> frozen = new TreeMap<>();
        for (Map.Entry<String, List<OntologyEntity>> entry : slotIndex.entrySet()) {
            frozen.put(entry.getKey(), Collections.unmodifiableList(entry.getValue()));
        }
        this.bySlot = Collections.unmodifiableMap(frozen);
    }

    public int size() {
        return byCode.size();
    }

    public OntologyEntity byCode(String code) {
        return byCode.get(code);
    }

    /** Members of a slot, ordered by code. Empty list when the slot is unknown. */
    public List<OntologyEntity> bySlot(String slot) {
        List<OntologyEntity> members = bySlot.get(slot);
        return members == null ? Collections.emptyList() : members;
    }

    public List<String> codes() {
        return Collections.unmodifiableList(new ArrayList<>(byCode.keySet()));
    }
}
