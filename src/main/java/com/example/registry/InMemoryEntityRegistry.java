package com.example.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Immutable in-memory registry. Member codes are returned in stable
 * lexicographic order so callers never observe nondeterministic ordering.
 */
public final class InMemoryEntityRegistry implements EntityRegistry {

    private final Map<String, EntityRegistryEntry> byCode;
    private final Map<String, List<String>> codesBySlot;

    public InMemoryEntityRegistry(List<EntityRegistryEntry> entries) {
        Map<String, EntityRegistryEntry> codeIndex = new LinkedHashMap<>();
        Map<String, List<String>> slotIndex = new TreeMap<>();
        for (EntityRegistryEntry entry : entries) {
            codeIndex.put(entry.code(), entry);
            slotIndex.computeIfAbsent(entry.slot(), k -> new ArrayList<>()).add(entry.code());
        }
        for (Map.Entry<String, List<String>> e : slotIndex.entrySet()) {
            Collections.sort(e.getValue());
        }
        this.byCode = Collections.unmodifiableMap(codeIndex);
        Map<String, List<String>> frozen = new TreeMap<>();
        for (Map.Entry<String, List<String>> e : slotIndex.entrySet()) {
            frozen.put(e.getKey(), List.copyOf(e.getValue()));
        }
        this.codesBySlot = Collections.unmodifiableMap(frozen);
    }

    @Override
    public Optional<EntityRegistryEntry> findByCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byCode.get(code));
    }

    @Override
    public List<String> findCodesBySlot(String slot) {
        if (slot == null) {
            return List.of();
        }
        return codesBySlot.getOrDefault(slot, List.of());
    }
}
