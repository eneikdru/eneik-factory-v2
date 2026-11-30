package com.eneik.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OntologyRegistryLoaderTest {

    private static final String RESOURCE = "/ontology/ontology-registry.json";

    private final ObjectMapper mapper = new ObjectMapper();
    private final OntologyRegistryLoader loader = new OntologyRegistryLoader(mapper);

    private OntologyRegistry loadCommitted() throws Exception {
        try (InputStream in = getClass().getResourceAsStream(RESOURCE)) {
            assertTrue(in != null, "committed ontology registry must exist on the classpath");
            return loader.load(in);
        }
    }

    @Test
    void committedRegistryHasExactlyTheExpectedIdentifiers() throws Exception {
        OntologyRegistry registry = loadCommitted();

        assertEquals(86, registry.entities().size());
        assertEquals(13, registry.slots().size());

        Set<String> entityIds = new HashSet<>();
        registry.entities().forEach(e -> entityIds.add(e.id()));
        for (int i = 1; i <= 86; i++) {
            assertTrue(entityIds.contains(String.format("ENT-%03d", i)), "missing ENT-" + i);
        }

        Set<String> slotIds = new HashSet<>();
        registry.slots().forEach(s -> slotIds.add(s.id()));
        for (int i = 0; i <= 12; i++) {
            assertTrue(slotIds.contains(String.format("SLOT-%02d", i)), "missing SLOT-" + i);
        }
    }

    @Test
    void everyEntityCarriesTierWeightsAndSlotReference() throws Exception {
        OntologyRegistry registry = loadCommitted();
        Set<String> slotIds = new HashSet<>();
        registry.slots().forEach(s -> slotIds.add(s.id()));

        for (OntologyRegistry.Entity entity : registry.entities()) {
            assertTrue(Set.of("T1", "T2", "T3").contains(entity.tier()), entity.id() + " tier");
            assertTrue(entity.baseWeight() > 0.0, entity.id() + " baseWeight");
            assertTrue(entity.maxWeight() >= entity.baseWeight(), entity.id() + " maxWeight");
            assertTrue(slotIds.contains(entity.slot()), entity.id() + " slot");
        }
    }

    @Test
    void tierWeightBandsMatchTheDeclaredPolicy() throws Exception {
        OntologyRegistry registry = loadCommitted();
        for (OntologyRegistry.Entity entity : registry.entities()) {
            switch (entity.tier()) {
                case "T1" -> {
                    assertEquals(1.0, entity.baseWeight(), 1e-9, entity.id());
                    assertEquals(1.5, entity.maxWeight(), 1e-9, entity.id());
                }
                case "T2" -> {
                    assertEquals(2.5, entity.baseWeight(), 1e-9, entity.id());
                    assertEquals(4.0, entity.maxWeight(), 1e-9, entity.id());
                }
                case "T3" -> {
                    assertEquals(5.0, entity.baseWeight(), 1e-9, entity.id());
                    assertEquals(8.0, entity.maxWeight(), 1e-9, entity.id());
                }
                default -> throw new AssertionError("unexpected tier " + entity.tier());
            }
        }
    }

    @Test
    void committedRegistryContainsNoHumanReadableNames() throws Exception {
        try (InputStream in = getClass().getResourceAsStream(RESOURCE)) {
            assertTrue(in != null);
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertFalse(raw.matches("(?s).*[A-Z][a-z]+ [A-Z][a-z]+.*"),
                    "registry must not contain human-readable proper names");
        }
    }

    @Test
    void missingEntityIdIsNamedInTheFailure() throws Exception {
        ObjectNode root = (ObjectNode) mapper.readTree(
                getClass().getResourceAsStream(RESOURCE));
        ArrayNode entities = (ArrayNode) root.get("entities");
        for (int i = 0; i < entities.size(); i++) {
            if ("ENT-042".equals(entities.get(i).get("id").asText())) {
                entities.remove(i);
                break;
            }
        }

        OntologyValidationException error = assertThrows(OntologyValidationException.class,
                () -> loader.validate(root));
        assertTrue(error.getMessage().contains("ENT-042"), error.getMessage());
    }

    @Test
    void duplicateEntityIdIsRejected() throws Exception {
        ObjectNode root = (ObjectNode) mapper.readTree(
                getClass().getResourceAsStream(RESOURCE));
        ArrayNode entities = (ArrayNode) root.get("entities");
        ObjectNode first = (ObjectNode) entities.get(0);
        ObjectNode duplicate = first.deepCopy();
        duplicate.put("id", first.get("id").asText());
        entities.set(1, duplicate);

        OntologyValidationException error = assertThrows(OntologyValidationException.class,
                () -> loader.validate(root));
        assertTrue(error.getMessage().contains("duplicate entity id"), error.getMessage());
    }
}
