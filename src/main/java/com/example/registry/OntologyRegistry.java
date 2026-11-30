package com.example.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * In-memory, code-only registry built from a validated ontology catalogue.
 *
 * <p>Lookups are by code or by slot and always return codes in a stable, deterministic order
 * (lexicographic by code), so repeated ingestion of the same file produces an identical state
 * and never duplicates records.
 */
public final class OntologyRegistry {

    private final Map<String, OntologyEntity> byCode;
    private final Map<String, List<OntologyEntity>> bySlot;

    private OntologyRegistry(Map<String, OntologyEntity> byCode, Map<String, List<OntologyEntity>> bySlot) {
        this.byCode = byCode;
        this.bySlot = bySlot;
    }

    public static OntologyRegistry from(List<OntologyEntity> entities) {
        Map<String, OntologyEntity> codeIndex = new TreeMap<>();
        Map<String, List<OntologyEntity>> slotIndex = new TreeMap<>();

        for (OntologyEntity entity : entities) {
            if (codeIndex.putIfAbsent(entity.getCode(), entity) != null) {
                throw OntologyCatalogueException.forCode(
                        OntologyCatalogueException.Reason.DUPLICATE_CODE, entity.getCode(), "duplicate");
            }
            slotIndex.computeIfAbsent(entity.getSlot(), k -> new ArrayList<>()).add(entity);
        }

        Map<String, List<OntologyEntity>> frozenSlots = new LinkedHashMap<>();
        for (Map.Entry<String, List<OntologyEntity>> e : slotIndex.entrySet()) {
            List<OntologyEntity> members = new ArrayList<>(e.getValue());
            members.sort((a, b) -> a.getCode().compareTo(b.getCode()));
            frozenSlots.put(e.getKey(), Collections.unmodifiableList(members));
        }

        return new OntologyRegistry(Collections.unmodifiableMap(codeIndex),
                Collections.unmodifiableMap(frozenSlots));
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

    public List<String> codesForSlot(String slot) {
        List<String> codes = new ArrayList<>();
        for (OntologyEntity entity : findBySlot(slot)) {
            codes.add(entity.getCode());
        }
        return Collections.unmodifiableList(codes);
    }
}
