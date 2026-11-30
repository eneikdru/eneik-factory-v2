package com.eneik.production.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the entity registry and resolves each entity's weights from the single
 * tier table. Validation failures name the entity code only.
 */
public final class WeightModelLoader {

    private final ObjectMapper objectMapper;

    public WeightModelLoader(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public List<RegisteredEntity> load(InputStream registryJson) {
        JsonNode root;
        try {
            root = objectMapper.readTree(registryJson);
        } catch (IOException e) {
            throw new WeightModelException("registry could not be parsed");
        }

        Map<String, TierWeight> suppliedTiers = readTiers(root.path("tiers"));
        TierWeightTable.validateAgainstCanonical(suppliedTiers);

        JsonNode entities = root.path("entities");
        if (!entities.isArray()) {
            throw new WeightModelException("registry has no entities array");
        }

        List<RegisteredEntity> result = new ArrayList<>();
        for (JsonNode entity : entities) {
            String code = entity.path("code").asText(null);
            if (code == null || code.isBlank()) {
                throw new WeightModelException("entity code is missing");
            }
            String tier = entity.path("tier").asText(null);
            TierWeight tierWeight = tier == null ? null : suppliedTiers.get(tier);
            if (tierWeight == null) {
                throw new WeightModelException("entity " + code + " has unknown tier");
            }
            if (tierWeight.baseWeight() > tierWeight.maxWeight()) {
                throw new WeightModelException("entity " + code + " has base weight above its maximum");
            }
            result.add(new RegisteredEntity(
                    code, tierWeight.tier(), tierWeight.baseWeight(), tierWeight.maxWeight()));
        }
        return result;
    }

    private Map<String, TierWeight> readTiers(JsonNode tiersNode) {
        if (!tiersNode.isObject()) {
            throw new WeightModelException("tier table is missing");
        }
        Map<String, TierWeight> tiers = new LinkedHashMap<>();
        tiersNode.fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            if (!value.hasNonNull("base_weight") || !value.hasNonNull("max_weight")) {
                throw new WeightModelException("tier " + entry.getKey() + " is incomplete");
            }
            tiers.put(entry.getKey(), new TierWeight(
                    entry.getKey(),
                    value.get("base_weight").asDouble(),
                    value.get("max_weight").asDouble()));
        });
        return tiers;
    }
}
