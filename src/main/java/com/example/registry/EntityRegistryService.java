package com.example.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Read-only registry lookup service.
 *
 * <p>Resolves a code to its owning slot and coded metadata, and a slot to its
 * member codes in stable order. No real-name field is ever exposed: the
 * registry resource carries only codes and coded metadata.
 */
public final class EntityRegistryService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^ENT-[0-9]{3,}$");
    private static final Pattern SLOT_PATTERN = Pattern.compile("^SLOT-[0-9]{3,}$");

    private final Map<String, EntityRecord> byCode;
    private final Map<String, List<String>> codesBySlot;

    public EntityRegistryService(Map<String, EntityRecord> byCode) {
        Map<String, EntityRecord> codeIndex = new LinkedHashMap<>();
        Map<String, List<String>> slotIndex = new LinkedHashMap<>();
        for (Map.Entry<String, EntityRecord> entry : byCode.entrySet()) {
            EntityRecord record = entry.getValue();
            codeIndex.put(entry.getKey(), record);
            slotIndex.computeIfAbsent(record.slot(), k -> new ArrayList<>()).add(entry.getKey());
        }
        for (List<String> members : slotIndex.values()) {
            Collections.sort(members);
        }
        this.byCode = Collections.unmodifiableMap(codeIndex);
        Map<String, List<String>> frozen = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : slotIndex.entrySet()) {
            frozen.put(entry.getKey(), Collections.unmodifiableList(entry.getValue()));
        }
        this.codesBySlot = Collections.unmodifiableMap(frozen);
    }

    /** Loads the registry from a classpath JSON resource. */
    public static EntityRegistryService fromClasspath(String resourcePath) {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = EntityRegistryService.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new RegistryException(RegistryError.REGISTRY_UNAVAILABLE);
            }
            JsonNode root = mapper.readTree(in);
            JsonNode entities = root.path("entities");
            if (!entities.isArray()) {
                throw new RegistryException(RegistryError.REGISTRY_UNAVAILABLE);
            }
            Map<String, EntityRecord> index = new LinkedHashMap<>();
            for (JsonNode node : entities) {
                String code = node.path("code").asText(null);
                String slot = node.path("slot").asText(null);
                if (code == null || slot == null) {
                    throw new RegistryException(RegistryError.REGISTRY_UNAVAILABLE);
                }
                Map<String, String> metadata = new LinkedHashMap<>();
                JsonNode meta = node.path("metadata");
                if (meta.isObject()) {
                    meta.fields().forEachRemaining(e -> metadata.put(e.getKey(), e.getValue().asText()));
                }
                index.put(code, new EntityRecord(code, slot, Collections.unmodifiableMap(metadata)));
            }
            return new EntityRegistryService(index);
        } catch (IOException e) {
            throw new RegistryException(RegistryError.REGISTRY_UNAVAILABLE);
        }
    }

    /** Resolves a code to its owning slot and coded metadata. */
    public EntityRecord resolveCode(String code) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw new RegistryException(RegistryError.INVALID_CODE);
        }
        EntityRecord record = byCode.get(code);
        if (record == null) {
            throw new RegistryException(RegistryError.UNKNOWN_CODE);
        }
        return record;
    }

    /** Resolves a slot to all member codes in stable (lexicographic) order. */
    public List<String> resolveSlot(String slot) {
        if (slot == null || !SLOT_PATTERN.matcher(slot).matches()) {
            throw new RegistryException(RegistryError.INVALID_SLOT);
        }
        List<String> members = codesBySlot.get(slot);
        if (members == null) {
            throw new RegistryException(RegistryError.UNKNOWN_SLOT);
        }
        return members;
    }

    public Optional<EntityRecord> findCode(String code) {
        return Optional.ofNullable(byCode.get(code));
    }
}
