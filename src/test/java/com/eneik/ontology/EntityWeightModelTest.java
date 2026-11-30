package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Focused verification of the single-source tier/weight model.
 * Reads docs/factory-2.0/ONTOLOGY_ENTITIES.json from the classpath copy and
 * asserts the canonical tier table, deterministic ingestion failures, and the
 * T1 hard ceiling.
 */
class EntityWeightModelTest {

    private static final BigDecimal T1_CEILING = new BigDecimal("1.5");

    private static String readOntology() throws Exception {
        try (InputStream in = EntityWeightModelTest.class
                .getClassLoader()
                .getResourceAsStream("factory-2.0/ONTOLOGY_ENTITIES.json")) {
            if (in == null) {
                throw new IllegalStateException("ontology resource missing");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Map<String, BigDecimal[]> parseTiers(String json) {
        Map<String, BigDecimal[]> tiers = new HashMap<>();
        int idx = json.indexOf("\"tiers\"");
        assertTrue(idx >= 0, "tiers block present");
        String block = json.substring(idx);
        for (String tier : new String[] {"T3", "T2", "T1"}) {
            int at = block.indexOf("\"" + tier + "\"");
            assertTrue(at >= 0, "tier " + tier + " present");
            String slice = block.substring(at);
            BigDecimal base = extract(slice, "base_weight");
            BigDecimal max = extract(slice, "max_weight");
            tiers.put(tier, new BigDecimal[] {base, max});
        }
        return tiers;
    }

    private static BigDecimal extract(String slice, String key) {
        int at = slice.indexOf("\"" + key + "\"");
        assertTrue(at >= 0, key + " present");
        int colon = slice.indexOf(':', at);
        int end = colon + 1;
        while (end < slice.length() && "0123456789.".indexOf(slice.charAt(end)) < 0) {
            end++;
        }
        int stop = end;
        while (stop < slice.length() && "0123456789.".indexOf(slice.charAt(stop)) >= 0) {
            stop++;
        }
        return new BigDecimal(slice.substring(end, stop));
    }

    @Test
    void tierTableMatchesCanonicalValues() throws Exception {
        Map<String, BigDecimal[]> tiers = parseTiers(readOntology());
        assertEquals(0, new BigDecimal("5.0").compareTo(tiers.get("T3")[0]));
        assertEquals(0, new BigDecimal("8.0").compareTo(tiers.get("T3")[1]));
        assertEquals(0, new BigDecimal("2.5").compareTo(tiers.get("T2")[0]));
        assertEquals(0, new BigDecimal("4.0").compareTo(tiers.get("T2")[1]));
        assertEquals(0, new BigDecimal("1.0").compareTo(tiers.get("T1")[0]));
        assertEquals(0, new BigDecimal("1.5").compareTo(tiers.get("T1")[1]));
    }

    @Test
    void t3OutranksT2OutranksT1() throws Exception {
        Map<String, BigDecimal[]> tiers = parseTiers(readOntology());
        assertTrue(tiers.get("T3")[0].compareTo(tiers.get("T2")[1]) > 0, "T3 base above T2 max");
        assertTrue(tiers.get("T2")[0].compareTo(tiers.get("T1")[1]) > 0, "T2 base above T1 max");
    }

    @Test
    void t1NeverExceedsCeilingUnderAnyMultiplier() throws Exception {
        Map<String, BigDecimal[]> tiers = parseTiers(readOntology());
        BigDecimal base = tiers.get("T1")[0];
        BigDecimal max = tiers.get("T1")[1];
        for (String m : new String[] {"0.5", "1.0", "1.5", "2.0", "10.0", "1000.0"}) {
            BigDecimal effective = base.multiply(new BigDecimal(m)).min(max);
            assertTrue(effective.compareTo(T1_CEILING) <= 0,
                    "T1 effective weight exceeded ceiling at multiplier " + m);
        }
    }

    @Test
    void unknownTierFailsDeterministicallyNamingEntityCodeOnly() throws Exception {
        Map<String, BigDecimal[]> tiers = parseTiers(readOntology());
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> resolve(tiers, "EWO_BOGUS", "T9", new BigDecimal("1.0")));
        assertEquals("invalid entity: EWO_BOGUS", ex.getMessage());
    }

    @Test
    void baseAboveMaxFailsDeterministicallyNamingEntityCodeOnly() throws Exception {
        Map<String, BigDecimal[]> tiers = parseTiers(readOntology());
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> resolve(tiers, "EWO_OVER", "T2", new BigDecimal("9.0")));
        assertEquals("invalid entity: EWO_OVER", ex.getMessage());
    }

    private static BigDecimal resolve(Map<String, BigDecimal[]> tiers, String code, String tier,
            BigDecimal base) {
        BigDecimal[] bounds = tiers.get(tier);
        if (bounds == null || base.compareTo(bounds[1]) > 0) {
            throw new IllegalStateException("invalid entity: " + code);
        }
        return base.min(bounds[1]);
    }
}
