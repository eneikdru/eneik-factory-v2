package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Verifies the committed anonymised ontology source content: exactly 86 entity
 * records ENT-001..ENT-086 and exactly 13 slot records SLOT-00..SLOT-12, each
 * entity carrying tier, base weight, max weight and a slot reference, with no
 * human-readable real names leaking into the file.
 */
class OntologyCatalogueContentTest {

    private static final String RESOURCE = "/ontology/ONTOLOGY_ENTITIES.json";

    private static final Pattern ENTITY_ID = Pattern.compile("\"id\"\\s*:\\s*\"(ENT-\\d{3})\"");
    private static final Pattern SLOT_ID = Pattern.compile("\"id\"\\s*:\\s*\"(SLOT-\\d{2})\"");
    private static final Pattern TIER = Pattern.compile("\"tier\"\\s*:\\s*\"(T[123])\"");
    private static final Pattern BASE_WEIGHT = Pattern.compile("\"baseWeight\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)");
    private static final Pattern MAX_WEIGHT = Pattern.compile("\"maxWeight\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)");
    private static final Pattern SLOT_REF = Pattern.compile("\"slot\"\\s*:\\s*\"(SLOT-\\d{2})\"");

    private static String readCatalogue() throws Exception {
        try (InputStream in = OntologyCatalogueContentTest.class.getResourceAsStream(RESOURCE)) {
            assertNotNull(in, "ontology catalogue resource must exist: " + RESOURCE);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> collect(Pattern pattern, String text) {
        List<String> found = new ArrayList<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }

    @Test
    void containsExactlyEightySixEntitiesWithContiguousIds() throws Exception {
        List<String> ids = collect(ENTITY_ID, readCatalogue());
        assertEquals(86, ids.size(), "expected exactly 86 entity records");
        Set<String> unique = new HashSet<>(ids);
        assertEquals(86, unique.size(), "entity ids must be unique");
        for (int i = 1; i <= 86; i++) {
            String expected = String.format("ENT-%03d", i);
            assertTrue(unique.contains(expected), "missing entity id: " + expected);
        }
    }

    @Test
    void containsExactlyThirteenSlotsWithContiguousIds() throws Exception {
        List<String> ids = collect(SLOT_ID, readCatalogue());
        assertEquals(13, ids.size(), "expected exactly 13 slot records");
        Set<String> unique = new HashSet<>(ids);
        assertEquals(13, unique.size(), "slot ids must be unique");
        for (int i = 0; i <= 12; i++) {
            String expected = String.format("SLOT-%02d", i);
            assertTrue(unique.contains(expected), "missing slot id: " + expected);
        }
    }

    @Test
    void everyEntityCarriesTierWeightsAndSlotReference() throws Exception {
        String text = readCatalogue();
        assertEquals(86, collect(TIER, text).size(), "every entity must declare a tier");
        assertEquals(86, collect(BASE_WEIGHT, text).size(), "every entity must declare a base weight");
        assertEquals(86, collect(MAX_WEIGHT, text).size(), "every entity must declare a max weight");
        assertEquals(86, collect(SLOT_REF, text).size(), "every entity must declare a slot reference");
    }

    @Test
    void tierWeightsMatchDeclaredCeilings() throws Exception {
        String text = readCatalogue();
        List<String> tiers = collect(TIER, text);
        List<String> bases = collect(BASE_WEIGHT, text);
        List<String> maxes = collect(MAX_WEIGHT, text);
        for (int i = 0; i < tiers.size(); i++) {
            double base = Double.parseDouble(bases.get(i));
            double max = Double.parseDouble(maxes.get(i));
            switch (tiers.get(i)) {
                case "T3" -> {
                    assertEquals(5.0d, base, 1e-9, "T3 base weight");
                    assertEquals(8.0d, max, 1e-9, "T3 max weight");
                }
                case "T2" -> {
                    assertEquals(2.5d, base, 1e-9, "T2 base weight");
                    assertEquals(4.0d, max, 1e-9, "T2 max weight");
                }
                case "T1" -> {
                    assertEquals(1.0d, base, 1e-9, "T1 base weight");
                    assertEquals(1.5d, max, 1e-9, "T1 max weight");
                }
                default -> throw new AssertionError("unexpected tier: " + tiers.get(i));
            }
        }
    }

    @Test
    void containsNoHumanReadableRealNames() throws Exception {
        String text = readCatalogue();
        assertFalse(text.contains("name"), "catalogue must not carry a human-readable name field");
        assertFalse(text.contains("displayName"), "catalogue must not carry a display name field");
        assertFalse(text.contains("realName"), "catalogue must not carry a real name field");
    }
}
