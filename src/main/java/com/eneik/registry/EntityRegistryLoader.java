package com.eneik.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the entity registry JSON and validates it against the canonical tier table.
 *
 * <p>Validation rules:</p>
 * <ul>
 *   <li>the JSON tier table must match {@link TierTable#canonical()} exactly;</li>
 *   <li>every entity must declare a known tier;</li>
 *   <li>every entity's base weight must not exceed its own maximum.</li>
 * </ul>
 *
 * <p>Errors name only the offending entity code (or tier), never the whole file.</p>
 */
public final class EntityRegistryLoader {

    private final ObjectMapper mapper;

    public EntityRegistryLoader() {
        this(new ObjectMapper());
    }

    public EntityRegistryLoader(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public List<RegistryEntity> load(InputStream in) throws IOException {
        JsonNode root = mapper.readTree(in);
        if (root == null || !root.isObject()) {
            throw new RegistryValidationException("registry root must be a JSON object");
        }

        Map<String, TierWeight> suppliedTiers = readTierTable(root.path("tiers"));
        TierTable.validateAgainstCanonical(suppliedTiers);

        JsonNode entities = root.path("entities");
        if (!entities.isArray()) {
            throw new RegistryValidationException("registry 'entities' must be an array");
        }

        List<RegistryEntity> result = new ArrayList<>();
        Iterator<JsonNode> it = entities.elements();
        while (it.hasNext()) {
            JsonNode node = it.next();
            String code = textOrNull(node, "code");
            if (code == null || code.isEmpty()) {
                throw new RegistryValidationException("entity is missing its code");
            }
            String tier = textOrNull(node, "tier");
            if (tier == null || tier.isEmpty()) {
                throw new RegistryValidationException("entity " + code + " is missing its tier");
            }
            TierWeight weight = TierTable.get(tier);
            if (weight == null) {
                throw new RegistryValidationException("entity " + code + " has unknown tier " + tier);
            }
            if (weight.baseWeight() > weight.maxWeight()) {
                throw new RegistryValidationException(
                        "entity " + code + " has base weight above its own maximum");
            }
            result.add(new RegistryEntity(code, tier, weight.baseWeight(), weight.maxWeight()));
        }
        return Collections.unmodifiableList(result);
    }

    private Map<String, TierWeight> readTierTable(JsonNode tiersNode) {
        if (!tiersNode.isObject()) {
            throw new RegistryValidationException("registry 'tiers' must be an object");
        }
        Map<String, TierWeight> tiers = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = tiersNode.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            JsonNode value = entry.getValue();
            if (!value.isObject()) {
                throw new RegistryValidationException("tier " + entry.getKey() + " must be an object");
            }
            JsonNode baseNode = value.get("base_weight");
            JsonNode maxNode = value.get("max_weight");
            if (baseNode == null || !baseNode.isNumber() || maxNode == null || !maxNode.isNumber()) {
                throw new RegistryValidationException(
                        "tier " + entry.getKey() + " must declare numeric base_weight and max_weight");
            }
            tiers.put(entry.getKey(),
                    new TierWeight(entry.getKey(), baseNode.asDouble(), maxNode.asDouble()));
        }
        return tiers;
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
