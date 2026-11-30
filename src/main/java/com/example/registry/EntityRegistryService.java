package com.example.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * In-memory registry of ontology entities keyed by code.
 *
 * <p>Ingestion is idempotent: records are keyed by code, so re-ingesting the
 * same catalogue leaves the registry state identical and creates no duplicates.
 * Slot queries return members in stable, deterministic code order.
 */
public class EntityRegistryService {

    private final Map<String, EntityRecord> byCode = new LinkedHashMap<>();

    /**
     * Ingests a parsed catalogue. Replaces the registry contents atomically
     * with the validated set, so a failed parse never leaves a partial state.
     */
    public synchronized void ingest(List<EntityRecord> records) {
        Map<String, EntityRecord> next = new LinkedHashMap<>();
        for (EntityRecord record : records) {
            if (next.putIfAbsent(record.getCode(), record) != null) {
                throw new RegistryException(RegistryError.DUPLICATE_CODE, "code=" + record.getCode());
            }
        }
        byCode.clear();
        byCode.putAll(next);
    }

    /** Ingests a catalogue from raw JSON text. */
    public synchronized void ingestJson(String json) {
        ingest(OntologyCatalogueParser.parse(json));
    }

    public synchronized int size() {
        return byCode.size();
    }

    public synchronized EntityRecord findByCode(String code) {
        return byCode.get(code);
    }

    /**
     * Returns the codes bound to the given slot, in stable ascending order.
     */
    public synchronized List<String> codesForSlot(String slot) {
        List<String> codes = new ArrayList<>();
        for (EntityRecord record : byCode.values()) {
            if (record.getSlot().equals(slot)) {
                codes.add(record.getCode());
            }
        }
        Collections.sort(codes);
        return codes;
    }

    /**
     * Returns a snapshot of all slot bindings, ordered by slot then code.
     */
    public synchronized Map<String, List<String>> slotIndex() {
        Map<String, List<String>> index = new TreeMap<>();
        for (EntityRecord record : byCode.values()) {
            index.computeIfAbsent(record.getSlot(), key -> new ArrayList<>()).add(record.getCode());
        }
        for (List<String> codes : index.values()) {
            Collections.sort(codes);
        }
        return index;
    }
}
