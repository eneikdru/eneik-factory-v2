package com.eneik.ontology;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Loads and validates the anonymised ontology registry.
 *
 * <p>Validation is deterministic and fails with the offending identifier named, so a
 * malformed registry cannot silently degrade into a partial ontology.</p>
 */
public final class OntologyRegistryLoader {

    public static final int EXPECTED_ENTITY_COUNT = 86;
    public static final int EXPECTED_SLOT_COUNT = 13;

    private static final Set<String> ALLOWED_TIERS = Set.of("T1", "T2", "T3");

    private final ObjectMapper mapper;

    public OntologyRegistryLoader(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public OntologyRegistry load(InputStream in) throws IOException {
        JsonNode root = mapper.readTree(in);
        return validate(root);
    }

    OntologyRegistry validate(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new OntologyValidationException("ontology registry root must be a JSON object");
        }

        List<OntologyRegistry.Slot> slots = parseSlots(root.path("slots"));
        List<OntologyRegistry.Entity> entities = parseEntities(root.path("entities"), slots);

        return new OntologyRegistry(root.path("version").asInt(1), slots, entities);
    }

    private List<OntologyRegistry.Slot> parseSlots(JsonNode node) {
        if (!node.isArray()) {
            throw new OntologyValidationException("ontology registry must contain a 'slots' array");
        }
        List<OntologyRegistry.Slot> slots = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode slot : node) {
            String id = requiredText(slot, "id", "slot");
            if (!seen.add(id)) {
                throw new OntologyValidationException("duplicate slot id: " + id);
            }
            slots.add(new OntologyRegistry.Slot(id, requiredText(slot, "label", id)));
        }
        if (slots.size() != EXPECTED_SLOT_COUNT) {
            throw new OntologyValidationException(
                    "expected " + EXPECTED_SLOT_COUNT + " slots but found " + slots.size());
        }
        for (int i = 0; i < EXPECTED_SLOT_COUNT; i++) {
            String expected = String.format("SLOT-%02d", i);
            if (!seen.contains(expected)) {
                throw new OntologyValidationException("missing slot id: " + expected);
            }
        }
        return slots;
    }

    private List<OntologyRegistry.Entity> parseEntities(JsonNode node, List<OntologyRegistry.Slot> slots) {
        if (!node.isArray()) {
            throw new OntologyValidationException("ontology registry must contain an 'entities' array");
        }
        Set<String> slotIds = new HashSet<>();
        for (OntologyRegistry.Slot slot : slots) {
            slotIds.add(slot.id());
        }

        List<OntologyRegistry.Entity> entities = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode entity : node) {
            String id = requiredText(entity, "id", "entity");
            if (!seen.add(id)) {
                throw new OntologyValidationException("duplicate entity id: " + id);
            }
            String tier = requiredText(entity, "tier", id);
            if (!ALLOWED_TIERS.contains(tier)) {
                throw new OntologyValidationException("entity " + id + " has unknown tier: " + tier);
            }
            double baseWeight = requiredNumber(entity, "baseWeight", id);
            double maxWeight = requiredNumber(entity, "maxWeight", id);
            if (baseWeight <= 0.0 || maxWeight < baseWeight) {
                throw new OntologyValidationException(
                        "entity " + id + " has inconsistent weights: base=" + baseWeight + " max=" + maxWeight);
            }
            String slot = requiredText(entity, "slot", id);
            if (!slotIds.contains(slot)) {
                throw new OntologyValidationException("entity " + id + " references unknown slot: " + slot);
            }
            entities.add(new OntologyRegistry.Entity(id, tier, baseWeight, maxWeight, slot));
        }

        if (entities.size() != EXPECTED_ENTITY_COUNT) {
            throw new OntologyValidationException(
                    "expected " + EXPECTED_ENTITY_COUNT + " entities but found " + entities.size());
        }
        for (int i = 1; i <= EXPECTED_ENTITY_COUNT; i++) {
            String expected = String.format("ENT-%03d", i);
            if (!seen.contains(expected)) {
                throw new OntologyValidationException("missing entity id: " + expected);
            }
        }
        return entities;
    }

    private static String requiredText(JsonNode node, String field, String owner) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw new OntologyValidationException(owner + " is missing required text field: " + field);
        }
        return value.asText();
    }

    private static double requiredNumber(JsonNode node, String field, String owner) {
        JsonNode value = node.get(field);
        if (value == null || !value.isNumber()) {
            throw new OntologyValidationException(owner + " is missing required numeric field: " + field);
        }
        return value.asDouble();
    }
}
