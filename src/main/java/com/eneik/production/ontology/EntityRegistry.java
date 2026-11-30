package com.eneik.production.ontology;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the tier table and the entity registry from one configuration source and
 * validates them at startup. The canonical tier values live here as the single
 * validation reference; they are never duplicated in entity or service code.
 */
public final class EntityRegistry {

    public static final String DEFAULT_RESOURCE = "/ontology/ONTOLOGY_ENTITIES.json";

    private static final Map<String, double[]> CANONICAL_TIERS;

    static {
        Map<String, double[]> tiers = new LinkedHashMap<>();
        tiers.put("T3", new double[] {5.0, 8.0});
        tiers.put("T2", new double[] {2.5, 4.0});
        tiers.put("T1", new double[] {1.0, 1.5});
        CANONICAL_TIERS = Collections.unmodifiableMap(tiers);
    }

    private final Map<String, TierWeight> tiers;
    private final Map<String, RegisteredEntity> entities;

    private EntityRegistry(Map<String, TierWeight> tiers, Map<String, RegisteredEntity> entities) {
        this.tiers = Collections.unmodifiableMap(tiers);
        this.entities = Collections.unmodifiableMap(entities);
    }

    public static EntityRegistry loadDefault() {
        try (InputStream in = EntityRegistry.class.getResourceAsStream(DEFAULT_RESOURCE)) {
            if (in == null) {
                throw new OntologyConfigException("ontology resource not found: " + DEFAULT_RESOURCE);
            }
            return load(in);
        } catch (IOException e) {
            throw new OntologyConfigException("failed to read ontology resource: " + DEFAULT_RESOURCE, e);
        }
    }

    public static EntityRegistry load(InputStream in) {
        JsonNode root;
        try {
            root = new ObjectMapper().readTree(in);
        } catch (IOException e) {
            throw new OntologyConfigException("ontology configuration is not valid JSON", e);
        }
        if (root == null || !root.isObject()) {
            throw new OntologyConfigException("ontology configuration must be a JSON object");
        }

        Map<String, TierWeight> tiers = parseTiers(root.get("tiers"));
        Map<String, RegisteredEntity> entities = parseEntities(root.get("entities"), tiers);
        return new EntityRegistry(tiers, entities);
    }

    private static Map<String, TierWeight> parseTiers(JsonNode tiersNode) {
        if (tiersNode == null || !tiersNode.isObject()) {
            throw new OntologyConfigException("ontology configuration is missing the tier table");
        }
        Map<String, TierWeight> tiers = new LinkedHashMap<>();
        for (Map.Entry<String, double[]> canonical : CANONICAL_TIERS.entrySet()) {
            String tier = canonical.getKey();
            JsonNode node = tiersNode.get(tier);
            if (node == null || !node.isObject()) {
                throw new OntologyConfigException("tier table is missing tier " + tier);
            }
            double base = requireNumber(node, "base_weight", tier);
            double max = requireNumber(node, "max_weight", tier);
            if (base != canonical.getValue()[0] || max != canonical.getValue()[1]) {
                throw new OntologyConfigException(
                        "tier " + tier + " contradicts the canonical weight table");
            }
            tiers.put(tier, new TierWeight(tier, base, max));
        }
        var names = tiersNode.fieldNames();
        while (names.hasNext()) {
            String extra = names.next();
            if (!CANONICAL_TIERS.containsKey(extra)) {
                throw new OntologyConfigException("tier table declares unknown tier " + extra);
            }
        }
        return tiers;
    }

    private static Map<String, RegisteredEntity> parseEntities(JsonNode entitiesNode, Map<String, TierWeight> tiers) {
        if (entitiesNode == null || !entitiesNode.isArray()) {
            throw new OntologyConfigException("ontology configuration is missing the entity list");
        }
        Map<String, RegisteredEntity> entities = new LinkedHashMap<>();
        List<String> codes = new ArrayList<>();
        for (JsonNode node : entitiesNode) {
            if (!node.isObject()) {
                throw new OntologyConfigException("entity entry must be a JSON object");
            }
            JsonNode codeNode = node.get("code");
            if (codeNode == null || !codeNode.isTextual() || codeNode.asText().isBlank()) {
                throw new OntologyConfigException("entity entry is missing a code");
            }
            String code = codeNode.asText();
            JsonNode tierNode = node.get("tier");
            if (tierNode == null || !tierNode.isTextual()) {
                throw new OntologyConfigException("entity " + code + " has no tier");
            }
            String tierName = tierNode.asText();
            TierWeight tierWeight = tiers.get(tierName);
            if (tierWeight == null) {
                throw new OntologyConfigException("entity " + code + " has unknown tier");
            }
            if (tierWeight.baseWeight() > tierWeight.maxWeight()) {
                throw new OntologyConfigException("entity " + code + " has base weight above its maximum");
            }
            if (entities.containsKey(code)) {
                throw new OntologyConfigException("entity " + code + " is registered more than once");
            }
            entities.put(code, new RegisteredEntity(code, tierWeight));
            codes.add(code);
        }
        return entities;
    }

    private static double requireNumber(JsonNode node, String field, String tier) {
        JsonNode value = node.get(field);
        if (value == null || !value.isNumber()) {
            throw new OntologyConfigException("tier " + tier + " is missing numeric " + field);
        }
        return value.asDouble();
    }

    public Map<String, TierWeight> tiers() {
        return tiers;
    }

    public Map<String, RegisteredEntity> entities() {
        return entities;
    }

    public RegisteredEntity entity(String code) {
        RegisteredEntity entity = entities.get(code);
        if (entity == null) {
            throw new OntologyConfigException("entity " + code + " is not registered");
        }
        return entity;
    }
}
