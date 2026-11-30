package com.eneik.factory.ontology;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/**
 * Validates the anonymised ontology source resource.
 *
 * <p>Invariants enforced (BARCAN-TAG-08):
 * <ul>
 *   <li>exactly 86 entities with ids ENT-001..ENT-086, no duplicates, none missing;</li>
 *   <li>exactly 13 slots with ids SLOT-00..SLOT-12, no duplicates, none missing;</li>
 *   <li>every entity carries tier (T1/T2/T3), baseWeight, maxWeight and a slot reference
 *       that resolves to a declared slot;</li>
 *   <li>tier weight bands are respected: T1 [1.0, 1.5], T2 [2.5, 4.0], T3 [5.0, 8.0];</li>
 *   <li>no string value hashes to a known blocked digest (blind SHA-256 leak guard).</li>
 * </ul>
 */
public final class OntologyValidator {

    public static final int EXPECTED_ENTITY_COUNT = 86;
    public static final int EXPECTED_SLOT_COUNT = 13;

    private static final Set<String> ALLOWED_TIERS = Set.of("T1", "T2", "T3");

    private final ObjectMapper mapper;
    private final Set<String> blockedDigests;

    public OntologyValidator(ObjectMapper mapper, Set<String> blockedDigests) {
        this.mapper = mapper;
        this.blockedDigests = Set.copyOf(blockedDigests);
    }

    public OntologyValidator(ObjectMapper mapper) {
        this(mapper, Set.of());
    }

    /** Parses and validates the ontology JSON document. */
    public OntologyDocument validate(InputStream in) throws IOException {
        JsonNode root = mapper.readTree(in);
        List<String> errors = new ArrayList<>();

        JsonNode slotsNode = root.path("slots");
        JsonNode entitiesNode = root.path("entities");
        if (!slotsNode.isArray()) {
            errors.add("missing or non-array field: slots");
        }
        if (!entitiesNode.isArray()) {
            errors.add("missing or non-array field: entities");
        }
        if (!errors.isEmpty()) {
            throw new OntologyValidationException(errors);
        }

        Set<String> slotIds = new HashSet<>();
        for (JsonNode slot : slotsNode) {
            String id = slot.path("id").asText("");
            if (id.isEmpty()) {
                errors.add("slot record without id");
                continue;
            }
            if (!slotIds.add(id)) {
                errors.add("duplicate slot id: " + id);
            }
        }
        for (int i = 0; i < EXPECTED_SLOT_COUNT; i++) {
            String expected = String.format("SLOT-%02d", i);
            if (!slotIds.contains(expected)) {
                errors.add("missing slot id: " + expected);
            }
        }
        if (slotIds.size() != EXPECTED_SLOT_COUNT) {
            errors.add("expected " + EXPECTED_SLOT_COUNT + " slots but found " + slotIds.size());
        }

        Set<String> entityIds = new HashSet<>();
        for (JsonNode entity : entitiesNode) {
            String id = entity.path("id").asText("");
            if (id.isEmpty()) {
                errors.add("entity record without id");
                continue;
            }
            if (!entityIds.add(id)) {
                errors.add("duplicate entity id: " + id);
            }
            String tier = entity.path("tier").asText("");
            if (!ALLOWED_TIERS.contains(tier)) {
                errors.add("entity " + id + " has invalid tier: '" + tier + "'");
            }
            if (!entity.hasNonNull("baseWeight") || !entity.get("baseWeight").isNumber()) {
                errors.add("entity " + id + " missing numeric baseWeight");
            }
            if (!entity.hasNonNull("maxWeight") || !entity.get("maxWeight").isNumber()) {
                errors.add("entity " + id + " missing numeric maxWeight");
            }
            String slot = entity.path("slot").asText("");
            if (slot.isEmpty()) {
                errors.add("entity " + id + " missing slot reference");
            } else if (!slotIds.contains(slot)) {
                errors.add("entity " + id + " references unknown slot: " + slot);
            }
            if (ALLOWED_TIERS.contains(tier) && entity.hasNonNull("baseWeight") && entity.hasNonNull("maxWeight")) {
                double base = entity.get("baseWeight").asDouble();
                double max = entity.get("maxWeight").asDouble();
                double[] band = bandFor(tier);
                if (base < band[0] || base > band[1]) {
                    errors.add("entity " + id + " baseWeight " + base + " outside " + tier + " band");
                }
                if (max < band[0] || max > band[1]) {
                    errors.add("entity " + id + " maxWeight " + max + " outside " + tier + " band");
                }
                if (max < base) {
                    errors.add("entity " + id + " maxWeight below baseWeight");
                }
            }
        }
        for (int i = 1; i <= EXPECTED_ENTITY_COUNT; i++) {
            String expected = String.format("ENT-%03d", i);
            if (!entityIds.contains(expected)) {
                errors.add("missing entity id: " + expected);
            }
        }
        if (entityIds.size() != EXPECTED_ENTITY_COUNT) {
            errors.add("expected " + EXPECTED_ENTITY_COUNT + " entities but found " + entityIds.size());
        }

        if (!blockedDigests.isEmpty()) {
            collectStringValues(root, errors);
        }

        if (!errors.isEmpty()) {
            throw new OntologyValidationException(errors);
        }
        return new OntologyDocument(slotIds, entityIds);
    }

    private void collectStringValues(JsonNode node, List<String> errors) {
        if (node.isTextual()) {
            String digest = sha256(node.asText());
            if (blockedDigests.contains(digest)) {
                errors.add("blocked digest detected in ontology string value");
            }
            return;
        }
        if (node.isContainerNode()) {
            for (JsonNode child : node) {
                collectStringValues(child, errors);
            }
        }
    }

    private static double[] bandFor(String tier) {
        return switch (tier) {
            case "T1" -> new double[] {1.0, 1.5};
            case "T2" -> new double[] {2.5, 4.0};
            case "T3" -> new double[] {5.0, 8.0};
            default -> throw new IllegalArgumentException("unknown tier: " + tier);
        };
    }

    public static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Immutable result of a successful validation. */
    public record OntologyDocument(Set<String> slotIds, Set<String> entityIds) {
    }

    /** Raised when the ontology document violates one or more invariants. */
    public static final class OntologyValidationException extends RuntimeException {
        private final List<String> violations;

        public OntologyValidationException(List<String> violations) {
            super(String.join("; ", violations));
            this.violations = List.copyOf(violations);
        }

        public List<String> violations() {
            return violations;
        }
    }
}
