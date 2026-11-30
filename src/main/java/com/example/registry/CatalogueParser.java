package com.example.registry;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal, dependency-light reader for the ontology catalogue document.
 *
 * <p>Accepts either a bare JSON array of entries or an object with an
 * {@code entities} array. Each entry keeps its declared {@code offset} when
 * present so validation errors can point at a stable file position.
 */
final class CatalogueParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CatalogueParser() {
    }

    static List<Map<String, Object>> parseEntries(String json) {
        Object root;
        try {
            root = MAPPER.readValue(json, new TypeReference<Object>() {
            });
        } catch (Exception e) {
            throw new RegistryException(RegistryError.MALFORMED_CATALOGUE, null, 0, "invalid_json");
        }
        List<?> rawEntries;
        if (root instanceof List) {
            rawEntries = (List<?>) root;
        } else if (root instanceof Map) {
            Object entities = ((Map<?, ?>) root).get("entities");
            if (!(entities instanceof List)) {
                throw new RegistryException(RegistryError.MALFORMED_CATALOGUE, null, 0, "missing_entities");
            }
            rawEntries = (List<?>) entities;
        } else {
            throw new RegistryException(RegistryError.MALFORMED_CATALOGUE, null, 0, "unexpected_root");
        }
        List<Map<String, Object>> entries = new ArrayList<>(rawEntries.size());
        for (Object raw : rawEntries) {
            if (!(raw instanceof Map)) {
                throw new RegistryException(RegistryError.MALFORMED_CATALOGUE, null, entries.size(), "entry_not_object");
            }
            Map<?, ?> source = (Map<?, ?>) raw;
            Map<String, Object> entry = new LinkedHashMap<>();
            for (Map.Entry<?, ?> pair : source.entrySet()) {
                entry.put(String.valueOf(pair.getKey()), pair.getValue());
            }
            entries.add(entry);
        }
        return entries;
    }

    static int offsetOf(Map<String, Object> entry, int fallbackIndex) {
        Object raw = entry.get("offset");
        if (raw instanceof Number) {
            return ((Number) raw).intValue();
        }
        return fallbackIndex;
    }
}
