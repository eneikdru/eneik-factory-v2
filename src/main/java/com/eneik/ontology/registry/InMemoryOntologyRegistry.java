package com.eneik.ontology.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Immutable snapshot of the ontology registry.
 *
 * <p>Constructed only from a fully validated entity list, so a partially
 * ingested catalogue can never be observed. Re-ingestion builds a new
 * snapshot and swaps it in atomically (see {@link OntologyIngestionService}).
 */
public final class InMemoryOntologyRegistry implements OntologyRegistry {

    private final Map<String, OntologyEntity> byCode;
    private final Map<String, List<OntologyEntity>> bySlot;

    public InMemoryOntologyRegistry(List<OntologyEntity> entities) {
        Map<String, OntologyEntity> codeIndex = new TreeMap<>();
        for (OntologyEntity entity : entities) {
            if (codeIndex.put(entity.code(), entity) != null) {
                throw OntologyIngestionException.ofCode(
                        OntologyIngestionException.Kind.DUPLICATE_CODE, entity.code());
            }
        }
        Map<String, List<OntologyEntity>> slotIndex = new TreeMap<>();
        for (OntologyEntity entity : codeIndex.values()) {
            slotIndex.computeIfAbsent(entity.slot(), k -> new ArrayList<>()).add(entity);
        }
        Map<String, List<OntologyEntity>> frozenSlots = new LinkedHashMap<>();
        for (Map.Entry<String, List<OntologyEntity>> entry : slotIndex.entrySet()) {
            List<OntologyEntity> members = new ArrayList<>(entry.getValue());
            members.sort((a, b) -> a.code().compareTo(b.code()));
            frozenSlots.put(entry.getKey(), Collections.unmodifiableList(members));
        }
        this.byCode = Collections.unmodifiableMap(codeIndex);
        this.bySlot = Collections.unmodifiableMap(frozenSlots);
    }

    @Override
    public int size() {
        return byCode.size();
    }

    @Override
    public Optional<OntologyEntity> findByCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byCode.get(code));
    }

    @Override
    public List<OntologyEntity> findBySlot(String slot) {
        if (slot == null) {
            return Collections.emptyList();
        }
        List<OntologyEntity> members = bySlot.get(slot);
        return members == null ? Collections.emptyList() : members;
    }

    @Override
    public List<OntologyEntity> all() {
        return Collections.unmodifiableList(new ArrayList<>(byCode.values()));
    }
}
