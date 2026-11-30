package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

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
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Verifies the committed anonymised ontology source content.
 *
 * <p>Guards the acceptance criteria for the coded registry data: exact identifier sets, per-entity
 * tier/weight/slot completeness, absence of human-readable names, and a blocked-digest check over
 * every string value in the file.
 */
class OntologySourceContentTest {

  private static final String ONTOLOGY_RESOURCE = "/ontology/ontology-entities.json";
  private static final String BLOCKED_HASHES_RESOURCE = "/ontology/blocked_hashes.json";

  private static final Pattern ENTITY_ID = Pattern.compile("ENT-\\d{3}");
  private static final Pattern SLOT_ID = Pattern.compile("SLOT-\\d{2}");
  private static final Set<String> ALLOWED_TIERS = Set.of("T1", "T2", "T3");

  private static JsonNode root;

  @BeforeAll
  static void load() throws IOException {
    ObjectMapper mapper = new ObjectMapper();
    try (InputStream in = OntologySourceContentTest.class.getResourceAsStream(ONTOLOGY_RESOURCE)) {
      assertNotNull(in, "ontology source content must be on the classpath at " + ONTOLOGY_RESOURCE);
      root = mapper.readTree(in);
    }
  }

  @Test
  void containsExactlyEightySixEntitiesWithContiguousIds() {
    JsonNode entities = root.get("entities");
    assertNotNull(entities, "entities array is required");
    assertTrue(entities.isArray(), "entities must be an array");
    assertEquals(86, entities.size(), "exactly 86 entity records are required");

    Set<String> seen = new LinkedHashSet<>();
    for (JsonNode entity : entities) {
      String id = entity.path("id").asText(null);
      assertNotNull(id, "every entity must carry an id");
      assertTrue(ENTITY_ID.matcher(id).matches(), "entity id must match ENT-NNN, got: " + id);
      assertTrue(seen.add(id), "duplicate entity id: " + id);
    }

    List<String> expected = new ArrayList<>();
    for (int i = 1; i <= 86; i++) {
      expected.add(String.format("ENT-%03d", i));
    }
    assertEquals(expected, new ArrayList<>(seen), "entity ids must be exactly ENT-001..ENT-086");
  }

  @Test
  void containsExactlyThirteenSlotsWithContiguousIds() {
    JsonNode slots = root.get("slots");
    assertNotNull(slots, "slots array is required");
    assertTrue(slots.isArray(), "slots must be an array");
    assertEquals(13, slots.size(), "exactly 13 slot records are required");

    Set<String> seen = new LinkedHashSet<>();
    for (JsonNode slot : slots) {
      String id = slot.path("id").asText(null);
      assertNotNull(id, "every slot must carry an id");
      assertTrue(SLOT_ID.matcher(id).matches(), "slot id must match SLOT-NN, got: " + id);
      assertTrue(seen.add(id), "duplicate slot id: " + id);
    }

    List<String> expected = new ArrayList<>();
    for (int i = 0; i <= 12; i++) {
      expected.add(String.format("SLOT-%02d", i));
    }
    assertEquals(expected, new ArrayList<>(seen), "slot ids must be exactly SLOT-00..SLOT-12");
  }

  @Test
  void everyEntityCarriesTierWeightsAndResolvableSlot() {
    Set<String> slotIds = new HashSet<>();
    for (JsonNode slot : root.get("slots")) {
      slotIds.add(slot.path("id").asText());
    }

    for (JsonNode entity : root.get("entities")) {
      String id = entity.path("id").asText();

      String tier = entity.path("tier").asText(null);
      assertNotNull(tier, id + " must carry a tier");
      assertTrue(ALLOWED_TIERS.contains(tier), id + " has unknown tier: " + tier);

      assertTrue(entity.hasNonNull("baseWeight"), id + " must carry a baseWeight");
      assertTrue(entity.hasNonNull("maxWeight"), id + " must carry a maxWeight");
      double base = entity.get("baseWeight").asDouble();
      double max = entity.get("maxWeight").asDouble();
      assertTrue(base > 0.0d, id + " baseWeight must be positive");
      assertTrue(max >= base, id + " maxWeight must be >= baseWeight");

      String slot = entity.path("slot").asText(null);
      assertNotNull(slot, id + " must carry a slot reference");
      assertTrue(slotIds.contains(slot), id + " references unknown slot: " + slot);
    }
  }

  @Test
  void tierWeightBandsMatchTheDeclaredThreeTierModel() {
    for (JsonNode entity : root.get("entities")) {
      String id = entity.path("id").asText();
      String tier = entity.path("tier").asText();
      double base = entity.get("baseWeight").asDouble();
      double max = entity.get("maxWeight").asDouble();

      switch (tier) {
        case "T1" -> {
          assertEquals(1.0d, base, 1e-9, id + " T1 base weight must be 1.0");
          assertEquals(1.5d, max, 1e-9, id + " T1 max weight must be 1.5");
        }
        case "T2" -> {
          assertEquals(2.5d, base, 1e-9, id + " T2 base weight must be 2.5");
          assertEquals(4.0d, max, 1e-9, id + " T2 max weight must be 4.0");
        }
        case "T3" -> {
          assertEquals(5.0d, base, 1e-9, id + " T3 base weight must be 5.0");
          assertEquals(8.0d, max, 1e-9, id + " T3 max weight must be 8.0");
        }
        default -> fail(id + " has unknown tier: " + tier);
      }
    }
  }

  @Test
  void noStringValueMatchesTheBlockedDigestSet() throws IOException, NoSuchAlgorithmException {
    Set<String> blocked = loadBlockedDigests();
    assertFalse(blocked.isEmpty(), "blocked digest set must not be empty");

    List<String> violations = new ArrayList<>();
    collectStringValues(root, violations);

    for (String value : violations) {
      String digest = sha256Hex(value);
      if (blocked.contains(digest)) {
        fail("blocked digest matched for a string value in the ontology source content");
      }
    }
  }

  @Test
  void missingEntityIdIsReportedByName() {
    ObjectMapper mapper = new ObjectMapper();
    JsonNode copy;
    try {
      copy = mapper.readTree(root.toString());
    } catch (IOException e) {
      throw new IllegalStateException("unable to copy ontology root", e);
    }

    com.fasterxml.jackson.databind.node.ArrayNode entities =
        (com.fasterxml.jackson.databind.node.ArrayNode) copy.get("entities");
    int removedIndex = -1;
    for (int i = 0; i < entities.size(); i++) {
      if ("ENT-042".equals(entities.get(i).path("id").asText())) {
        removedIndex = i;
        break;
      }
    }
    assertTrue(removedIndex >= 0, "fixture must contain ENT-042");
    entities.remove(removedIndex);

    String error = validateEntityIds(copy);
    assertNotNull(error, "validation must fail when an entity id is missing");
    assertTrue(error.contains("ENT-042"), "failure message must name the missing id, got: " + error);
  }

  private static String validateEntityIds(JsonNode candidate) {
    JsonNode entities = candidate.get("entities");
    if (entities == null || !entities.isArray()) {
      return "entities array is missing";
    }
    Set<String> present = new HashSet<>();
    for (JsonNode entity : entities) {
      present.add(entity.path("id").asText());
    }
    for (int i = 1; i <= 86; i++) {
      String expected = String.format("ENT-%03d", i);
      if (!present.contains(expected)) {
        return "missing entity id: " + expected;
      }
    }
    return null;
  }

  private static Set<String> loadBlockedDigests() throws IOException {
    Set<String> digests = new HashSet<>();
    try (InputStream in =
        OntologySourceContentTest.class.getResourceAsStream(BLOCKED_HASHES_RESOURCE)) {
      if (in == null) {
        return digests;
      }
      JsonNode node = new ObjectMapper().readTree(in);
      collectDigests(node, digests);
    }
    return digests;
  }

  private static void collectDigests(JsonNode node, Set<String> out) {
    if (node == null) {
      return;
    }
    if (node.isTextual()) {
      String text = node.asText();
      if (text.matches("[0-9a-fA-F]{64}")) {
        out.add(text.toLowerCase(java.util.Locale.ROOT));
      }
      return;
    }
    if (node.isArray()) {
      for (JsonNode child : node) {
        collectDigests(child, out);
      }
      return;
    }
    if (node.isObject()) {
      Iterator<String> names = node.fieldNames();
      while (names.hasNext()) {
        String name = names.next();
        if (name.matches("[0-9a-fA-F]{64}")) {
          out.add(name.toLowerCase(java.util.Locale.ROOT));
        }
        collectDigests(node.get(name), out);
      }
    }
  }

  private static void collectStringValues(JsonNode node, List<String> out) {
    if (node == null) {
      return;
    }
    if (node.isTextual()) {
      out.add(node.asText());
      return;
    }
    if (node.isArray()) {
      for (JsonNode child : node) {
        collectStringValues(child, out);
      }
      return;
    }
    if (node.isObject()) {
      Iterator<String> names = node.fieldNames();
      while (names.hasNext()) {
        collectStringValues(node.get(names.next()), out);
      }
    }
  }

  private static String sha256Hex(String value) throws NoSuchAlgorithmException {
    MessageDigest digest = MessageDigest.getInstance("SHA-256");
    byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
    return HexFormat.of().formatHex(hashed);
  }
}
