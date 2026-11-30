package com.eneik.factory.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Verifies the committed anonymised ontology source content against the
 * storage-level invariants declared in V20261129223423218.
 */
class OntologySourceSchemaTest {

    private static final Pattern ENTITY_ID = Pattern.compile("^ENT-0[0-8][0-9]$");
    private static final Pattern SLOT_ID = Pattern.compile("^SLOT-(0[0-9]|1[0-2])$");

    private static JsonNode catalogue;
    private static Set<String> blockedDigests;

    @BeforeAll
    static void load() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = OntologySourceSchemaTest.class
                .getResourceAsStream("/ontology/ONTOLOGY_ENTITIES.json")) {
            assertNotNull(in, "ontology source file must be on the classpath");
            catalogue = mapper.readTree(in);
        }
        try (InputStream in = OntologySourceSchemaTest.class
                .getResourceAsStream("/ontology/blocked_hashes.json")) {
            assertNotNull(in, "blocked digest set must be on the classpath");
            blockedDigests = new HashSet<>();
            for (JsonNode node : mapper.readTree(in)) {
                blockedDigests.add(node.asText().toLowerCase());
            }
        }
    }

    @Test
    void containsExactly86EntitiesAnd13Slots() {
        List<String> entityIds = new ArrayList<>();
        for (JsonNode entity : catalogue.get("entities")) {
            entityIds.add(entity.get("id").asText());
        }
        assertEquals(86, entityIds.size(), "entity count");
        assertEquals(86, new HashSet<>(entityIds).size(), "entity ids must be unique");
        for (int i = 1; i <= 86; i++) {
            String expected = String.format("ENT-%03d", i);
            assertTrue(entityIds.contains(expected), "missing entity id: " + expected);
        }

        List<String> slotIds = new ArrayList<>();
        for (JsonNode slot : catalogue.get("slots")) {
            slotIds.add(slot.get("id").asText());
        }
        assertEquals(13, slotIds.size(), "slot count");
        assertEquals(13, new HashSet<>(slotIds).size(), "slot ids must be unique");
        for (int i = 0; i <= 12; i++) {
            String expected = String.format("SLOT-%02d", i);
            assertTrue(slotIds.contains(expected), "missing slot id: " + expected);
        }
    }

    @Test
    void everyEntityCarriesTierWeightsAndSlotReference() {
        Set<String> slotIds = new HashSet<>();
        for (JsonNode slot : catalogue.get("slots")) {
            slotIds.add(slot.get("id").asText());
        }
        for (JsonNode entity : catalogue.get("entities")) {
            String id = entity.get("id").asText();
            assertTrue(ENTITY_ID.matcher(id).matches(), "bad entity id format: " + id);

            String tier = entity.get("tier").asText();
            assertTrue(Set.of("T1", "T2", "T3").contains(tier), "bad tier for " + id);

            double base = entity.get("baseWeight").asDouble();
            double max = entity.get("maxWeight").asDouble();
            assertTrue(base > 0, "base weight must be positive for " + id);
            assertTrue(max >= base, "max weight below base for " + id);
            switch (tier) {
                case "T1" -> {
                    assertEquals(1.0, base, 1e-9, "T1 base weight for " + id);
                    assertTrue(max <= 1.5 + 1e-9, "T1 ceiling for " + id);
                }
                case "T2" -> {
                    assertEquals(2.5, base, 1e-9, "T2 base weight for " + id);
                    assertTrue(max <= 4.0 + 1e-9, "T2 ceiling for " + id);
                }
                default -> {
                    assertEquals(5.0, base, 1e-9, "T3 base weight for " + id);
                    assertTrue(max <= 8.0 + 1e-9, "T3 ceiling for " + id);
                }
            }

            String slot = entity.get("slot").asText();
            assertTrue(SLOT_ID.matcher(slot).matches(), "bad slot id for " + id);
            assertTrue(slotIds.contains(slot), "dangling slot reference for " + id);
        }
    }

    @Test
    void noStringValueMatchesBlockedDigestSet() throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        List<String> values = new ArrayList<>();
        collectStrings(catalogue, values);
        for (String value : values) {
            String hash = HexFormat.of().formatHex(
                    digest.digest(value.getBytes(StandardCharsets.UTF_8)));
            assertFalse(blockedDigests.contains(hash),
                    "blocked digest matched a catalogue string value");
        }
    }

    @Test
    void missingEntityIdIsReportedByName() {
        List<String> entityIds = new ArrayList<>();
        for (JsonNode entity : catalogue.get("entities")) {
            entityIds.add(entity.get("id").asText());
        }
        entityIds.remove("ENT-042");
        String failure = validate(entityIds);
        assertNotNull(failure, "validation must fail when an entity id is missing");
        assertTrue(failure.contains("ENT-042"), "failure must name the missing id");
    }

    private static String validate(List<String> entityIds) {
        Set<String> present = new HashSet<>(entityIds);
        for (int i = 1; i <= 86; i++) {
            String expected = String.format("ENT-%03d", i);
            if (!present.contains(expected)) {
                return "missing entity id: " + expected;
            }
        }
        return null;
    }

    private static void collectStrings(JsonNode node, List<String> out) {
        if (node.isTextual()) {
            out.add(node.asText());
        } else if (node.isContainerNode()) {
            for (JsonNode child : node) {
                collectStrings(child, out);
            }
        }
    }
}
