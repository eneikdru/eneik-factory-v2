package com.eneik.ontology;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Immutable, validated registry of coded ontology entities.
 *
 * <p>Lookups work on codes alone. Slot queries return members in stable
 * deterministic order (ascending code), so repeated ingestion of the same file
 * produces an identical registry.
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
        Map<String, List<OntologyEntity>> frozenSlots = new TreeMap<>();
        for (Map.Entry<String, List<OntologyEntity>> entry : slotIndex.entrySet()) {
            frozenSlots.put(entry.getKey(), Collections.unmodifiableList(entry.getValue()));
        }
        this.bySlot = Collections.unmodifiableMap(frozenSlots);
    }

    public int size() {
        return byCode.size();
    }

    public Optional<OntologyEntity> findByCode(String code) {
        return Optional.ofNullable(byCode.get(code));
    }

    public List<OntologyEntity> findBySlot(String slot) {
        List<OntologyEntity> members = bySlot.get(slot);
        return members == null ? Collections.emptyList() : members;
    }

    public List<String> slots() {
        return new ArrayList<>(bySlot.keySet());
    }

    public List<OntologyEntity> all() {
        return new ArrayList<>(byCode.values());
    }
}
