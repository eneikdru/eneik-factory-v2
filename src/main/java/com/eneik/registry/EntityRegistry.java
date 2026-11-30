package com.eneik.registry;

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
import java.util.TreeMap;

/**
 * Immutable in-memory registry loaded once from the ontology JSON resource.
 *
 * <p>Read-only by construction: all maps are unmodifiable and member code
 * lists are sorted, so slot resolution is stable and idempotent.
 */
public final class EntityRegistry {

    private final Map<String, EntityRecord> byCode;
    private final Map<String, SlotRecord> bySlot;

    private EntityRegistry(Map<String, EntityRecord> byCode, Map<String, SlotRecord> bySlot) {
        this.byCode = Collections.unmodifiableMap(byCode);
        this.bySlot = Collections.unmodifiableMap(bySlot);
    }

    public static EntityRegistry load(String resourcePath, ObjectMapper mapper) {
        try (InputStream stream = EntityRegistry.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("registry resource missing: " + resourcePath);
            }
            JsonNode root = mapper.readTree(stream);
            return fromJson(root);
        } catch (IOException e) {
            throw new IllegalStateException("registry resource unreadable: " + resourcePath, e);
        }
    }

    static EntityRegistry fromJson(JsonNode root) {
        Map<String, SlotRecord> slots = new LinkedHashMap<>();
        for (JsonNode slotNode : root.path("slots")) {
            String slot = slotNode.path("slot").asText();
            List<String> members = new ArrayList<>();
            for (JsonNode member : slotNode.path("members")) {
                members.add(member.asText());
            }
            Collections.sort(members);
            slots.put(slot, new SlotRecord(
                    slot,
                    slotNode.path("base_weight").asDouble(),
                    slotNode.path("max_weight").asDouble(),
                    members));
        }

        Map<String, EntityRecord> entities = new TreeMap<>();
        for (JsonNode entityNode : root.path("entities")) {
            EntityRecord record = new EntityRecord(
                    entityNode.path("code").asText(),
                    entityNode.path("slot").asText(),
                    entityNode.path("kind").asText(),
                    entityNode.path("label").asText());
            entities.put(record.code(), record);
        }

        return new EntityRegistry(entities, slots);
    }

    public Optional<EntityRecord> findByCode(String code) {
        return Optional.ofNullable(byCode.get(code));
    }

    public Optional<SlotRecord> findBySlot(String slot) {
        return Optional.ofNullable(bySlot.get(slot));
    }
}
