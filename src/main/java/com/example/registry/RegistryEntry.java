package com.example.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Coded registry entry. Deliberately has no real-name field: only code, slot
 * and coded metadata are carried.
 */
public record RegistryEntry(String code, String slot, Map<String, String> metadata) {

    public RegistryEntry {
        if (code == null || slot == null) {
            throw new IllegalArgumentException("code and slot are required");
        }
        metadata = metadata == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(metadata));
    }
}
