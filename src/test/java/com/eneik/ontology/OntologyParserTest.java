package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OntologyParserTest {

    private static OntologyDocument loadCommitted() throws Exception {
        try (InputStream in = OntologyParserTest.class.getResourceAsStream("/ontology/ontology-base.yaml")) {
            if (in == null) {
                throw new IllegalStateException("ontology-base.yaml not found on classpath");
            }
            return OntologyParser.parse(in);
        }
    }

    @Test
    void committedFileHasExactly86EntitiesAnd13Slots() throws Exception {
        OntologyDocument document = loadCommitted();
        assertEquals(86, document.entities().size());
        assertEquals(13, document.slots().size());

        Set<String> entityIds = new HashSet<>();
        for (OntologyRecord record : document.entities()) {
            entityIds.add(record.id());
        }
        for (int i = 1; i <= 86; i++) {
            assertTrue(entityIds.contains(String.format("ENT-%03d", i)), "missing ENT-" + i);
        }

        Set<String> slotIds = new HashSet<>();
        for (OntologySlot slot : document.slots()) {
            slotIds.add(slot.id());
        }
        for (int i = 0; i < 13; i++) {
            assertTrue(slotIds.contains(String.format("SLOT-%02d", i)), "missing SLOT-" + i);
        }
    }

    @Test
    void everyEntityCarriesTierWeightsAndSlotReference() throws Exception {
        OntologyDocument document = loadCommitted();
        Set<String> slotIds = new HashSet<>();
        for (OntologySlot slot : document.slots()) {
            slotIds.add(slot.id());
        }
        for (OntologyRecord record : document.entities()) {
            assertTrue(Set.of("T1", "T2", "T3").contains(record.tier()), record.id());
            assertTrue(record.baseWeight() > 0.0, record.id());
            assertTrue(record.maxWeight() >= record.baseWeight(), record.id());
            assertTrue(slotIds.contains(record.slot()), record.id());
        }
    }

    @Test
    void malformedFileMissingOneEntityIdFailsNamingTheMissingId() {
        String malformed = "version: 1\n"
                + "slots:\n"
                + "  - id: SLOT-00\n"
                + "  - id: SLOT-01\n"
                + "entities:\n"
                + "  - id: ENT-001\n"
                + "    tier: T1\n"
                + "    baseWeight: 1.0\n"
                + "    maxWeight: 1.5\n"
                + "    slot: SLOT-00\n";

        OntologyValidationException ex = assertThrows(OntologyValidationException.class,
                () -> OntologyParser.parse(malformed));
        assertTrue(ex.getMessage().contains("SLOT-02") || ex.getMessage().contains("slots"),
                "expected slot count failure, got: " + ex.getMessage());
    }

    @Test
    void missingEntityIdIsNamedInTheFailureMessage() {
        StringBuilder text = new StringBuilder("version: 1\nslots:\n");
        for (int i = 0; i < 13; i++) {
            text.append("  - id: SLOT-").append(String.format("%02d", i)).append("\n");
        }
        text.append("entities:\n");
        for (int i = 1; i <= 86; i++) {
            if (i == 42) {
                continue;
            }
            text.append("  - id: ENT-").append(String.format("%03d", i)).append("\n")
                    .append("    tier: T1\n")
                    .append("    baseWeight: 1.0\n")
                    .append("    maxWeight: 1.5\n")
                    .append("    slot: SLOT-00\n");
        }

        OntologyValidationException ex = assertThrows(OntologyValidationException.class,
                () -> OntologyParser.parse(text.toString()));
        assertTrue(ex.getMessage().contains("ENT-042"), "expected ENT-042 in: " + ex.getMessage());
    }
}
