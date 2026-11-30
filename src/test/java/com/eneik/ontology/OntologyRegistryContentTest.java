package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Verifies the committed ontology registry resource against the acceptance criteria.
 */
class OntologyRegistryContentTest {

    private static final String RESOURCE = "/ontology/entity-registry.json";

    private static OntologyRegistryValidator.Registry registry;

    @BeforeAll
    static void load() throws Exception {
        try (InputStream in = OntologyRegistryContentTest.class.getResourceAsStream(RESOURCE)) {
            assertTrue(in != null, "registry resource must exist on the classpath: " + RESOURCE);
            JsonNode root = new ObjectMapper().readTree(in);
            registry = parse(root);
        }
    }

    private static OntologyRegistryValidator.Registry parse(JsonNode root) {
        List<OntologyRegistryValidator.Slot> slots = new ArrayList<>();
        for (JsonNode node : root.get("slots")) {
            slots.add(new OntologyRegistryValidator.Slot(node.get("id").asText(), node.get("label").asText()));
        }
        List<OntologyRegistryValidator.Entity> entities = new ArrayList<>();
        for (JsonNode node : root.get("entities")) {
            entities.add(new OntologyRegistryValidator.Entity(
                    node.get("id").asText(),
                    node.get("tier").asText(),
                    node.get("baseWeight").asDouble(),
                    node.get("maxWeight").asDouble(),
                    node.get("slot").asText()));
        }
        return new OntologyRegistryValidator.Registry(slots, entities);
    }

    @Test
    void committedRegistryIsValid() {
        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(registry, Set.of());
        assertTrue(result.valid(), () -> "registry must be valid but got: " + result.errors());
    }

    @Test
    void containsExactly86EntitiesAnd13Slots() {
        assertEquals(86, registry.entities().size());
        assertEquals(13, registry.slots().size());
    }

    @Test
    void everyEntityCarriesTierWeightsAndSlot() {
        for (OntologyRegistryValidator.Entity entity : registry.entities()) {
            assertTrue(entity.tier() != null && !entity.tier().isBlank(), entity.id() + " must carry a tier");
            assertTrue(entity.baseWeight() > 0.0, entity.id() + " must carry a positive base weight");
            assertTrue(entity.maxWeight() >= entity.baseWeight(), entity.id() + " max weight must not be below base");
            assertTrue(entity.slot() != null && !entity.slot().isBlank(), entity.id() + " must reference a slot");
        }
    }

    @Test
    void missingEntityIdIsReportedByName() {
        List<OntologyRegistryValidator.Entity> truncated = new ArrayList<>(registry.entities());
        truncated.removeIf(e -> e.id().equals("ENT-042"));
        OntologyRegistryValidator.Registry broken =
                new OntologyRegistryValidator.Registry(registry.slots(), truncated);

        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(broken, Set.of());

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("ENT-042")),
                () -> "expected an error naming ENT-042 but got: " + result.errors());
    }

    @Test
    void blockedDigestMatchIsRejected() {
        String blockedValue = registry.slots().get(0).label();
        Set<String> blocked = new HashSet<>();
        blocked.add(OntologyRegistryValidator.sha256Hex(blockedValue));

        OntologyRegistryValidator.Result result = OntologyRegistryValidator.validate(registry, blocked);

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(e -> e.startsWith("blocked digest match")));
    }
}
