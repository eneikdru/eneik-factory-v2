package com.eneik.registry.weight;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Loads the ontology entity catalogue and attaches tier, base weight and maximum weight to every
 * entity from the single {@link TierWeightTable}.
 *
 * <p>Ingestion is all-or-nothing: any entity with an unknown tier or a base weight above its own
 * maximum aborts the load with a deterministic error naming the entity code only.
 */
public final class WeightModelLoader {

    private static final String ENTITIES_FIELD = "entities";
    private static final String CODE_FIELD = "code";
    private static final String TIER_FIELD = "tier";

    private final TierWeightTable tierTable;
    private final ObjectMapper objectMapper;

    public WeightModelLoader(TierWeightTable tierTable) {
        this(tierTable, new ObjectMapper());
    }

    public WeightModelLoader(TierWeightTable tierTable, ObjectMapper objectMapper) {
        if (tierTable == null) {
            throw new WeightModelException("tier table must not be null");
        }
        if (objectMapper == null) {
            throw new WeightModelException("object mapper must not be null");
        }
        this.tierTable = tierTable;
        this.objectMapper = objectMapper;
    }

    /** Loads entities from a classpath resource. */
    public List<WeightedEntity> loadFromClasspath(String resourcePath) {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new WeightModelException("catalogue resource not found: " + resourcePath);
            }
            return load(in);
        } catch (IOException e) {
            throw new WeightModelException("failed to read catalogue resource: " + resourcePath, e);
        }
    }

    /** Loads entities from an open stream. The stream is not closed by this method. */
    public List<WeightedEntity> load(InputStream in) {
        JsonNode root;
        try {
            root = objectMapper.readTree(in);
        } catch (IOException e) {
            throw new WeightModelException("failed to parse entity catalogue", e);
        }
        return load(root);
    }

    /** Loads entities from an already-parsed catalogue document. */
    public List<WeightedEntity> load(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new WeightModelException("entity catalogue must be a JSON object");
        }
        JsonNode entities = root.get(ENTITIES_FIELD);
        if (entities == null || !entities.isArray()) {
            throw new WeightModelException("entity catalogue must contain an 'entities' array");
        }
        List<WeightedEntity> result = new ArrayList<>(entities.size());
        for (JsonNode node : entities) {
            result.add(toWeightedEntity(node));
        }
        return List.copyOf(result);
    }

    private WeightedEntity toWeightedEntity(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new WeightModelException("entity entry must be a JSON object");
        }
        JsonNode codeNode = node.get(CODE_FIELD);
        if (codeNode == null || !codeNode.isTextual() || codeNode.asText().isBlank()) {
            throw new WeightModelException("entity entry is missing a 'code'");
        }
        String code = codeNode.asText();
        JsonNode tierNode = node.get(TIER_FIELD);
        if (tierNode == null || !tierNode.isTextual()) {
            throw new WeightModelException("entity " + code + " is missing a 'tier'");
        }
        WeightTier tier;
        try {
            tier = WeightTier.fromCode(tierNode.asText());
        } catch (WeightModelException e) {
            throw new WeightModelException("entity " + code + " has an unknown tier");
        }
        TierWeight entry = tierTable.require(tier);
        double baseWeight = entry.baseWeight();
        double maxWeight = entry.maxWeight();
        if (baseWeight > maxWeight) {
            throw new WeightModelException("entity " + code + " has a base weight above its maximum weight");
        }
        return new WeightedEntity(code, tier, baseWeight, maxWeight);
    }
}
