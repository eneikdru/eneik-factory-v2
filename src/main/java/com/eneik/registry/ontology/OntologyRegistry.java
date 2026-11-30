package com.eneik.registry.ontology;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Immutable, validated registry of coded ontology entities.
 *
 * <p>Invariants:
 * <ul>
 *   <li>Every entity code is unique.</li>
 *   <li>Every entity is bound to exactly one slot.</li>
 *   <li>Lookups by slot return members in stable, deterministic code order.</li>
 *   <li>Re-ingesting the same catalogue yields an identical registry (idempotent).</li>
 * </ul>
 */
public final class OntologyRegistry {

    private final Map<String, OntologyEntity> byCode;
    private final Map<String, List<OntologyEntity>> bySlot;

    OntologyRegistry(Map<String, OntologyEntity> byCode) {
        this.byCode = Collections.unmodifiableMap(new LinkedHashMap<>(byCode));

        Map<String, List<OntologyEntity>> grouped = new TreeMap<>();
        for (OntologyEntity entity : byCode.values()) {
            grouped.computeIfAbsent(entity.getSlot(), k -> new ArrayList<>()).add(entity);
        }
        Map<String, List<OntologyEntity>> frozen = new TreeMap<>();
        for (Map.Entry<String, List<OntologyEntity>> entry : grouped.entrySet()) {
            List<OntologyEntity> members = new ArrayList<>(entry.getValue());
            members.sort((a, b) -> a.getCode().compareTo(b.getCode()));
            frozen.put(entry.getKey(), Collections.unmodifiableList(members));
        }
        this.bySlot = Collections.unmodifiableMap(frozen);
    }

    public int size() {
        return byCode.size();
    }

    public boolean containsCode(String code) {
        return byCode.containsKey(code);
    }

    public OntologyEntity getByCode(String code) {
        return byCode.get(code);
    }

    /** Members of a slot, ordered by code ascending. Empty list if the slot is unknown. */
    public List<OntologyEntity> getBySlot(String slot) {
        List<OntologyEntity> members = bySlot.get(slot);
        return members == null ? Collections.emptyList() : members;
    }

    public List<String> codesForSlot(String slot) {
        List<String> codes = new ArrayList<>();
        for (OntologyEntity entity : getBySlot(slot)) {
            codes.add(entity.getCode());
        }
        return Collections.unmodifiableList(codes);
    }

    public List<String> allCodes() {
        List<String> codes = new ArrayList<>(byCode.keySet());
        Collections.sort(codes);
        return Collections.unmodifiableList(codes);
    }

    public List<String> allSlots() {
        return Collections.unmodifiableList(new ArrayList<>(bySlot.keySet()));
    }
}
