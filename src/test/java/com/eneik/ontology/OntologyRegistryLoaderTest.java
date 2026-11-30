package com.eneik.ontology;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OntologyRegistryLoaderTest {

    private final OntologyRegistryLoader loader = new OntologyRegistryLoader();

    private static InputStream json(String body) {
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void loadsCatalogueWithUniqueCodesBoundToSlots() throws Exception {
        Path catalogue = Path.of("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
        OntologyRegistry registry;
        try (InputStream in = Files.newInputStream(catalogue)) {
            registry = loader.load(in);
        }
        assertEquals(86, registry.size());
        for (int i = 1; i <= 86; i++) {
            String code = String.format("ENT-%03d", i);
            assertTrue(registry.findByCode(code).isPresent(), "missing " + code);
            String slot = registry.findByCode(code).orElseThrow().slot();
            assertTrue(slot.matches("SLOT-\\d{2}"), "bad slot for " + code);
        }
    }

    @Test
    void rejectsMissingCodeWithoutLeakingName() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> loader.load(json("[{\"name\":\"SecretName\",\"slot\":\"SLOT-00\"}]")));
        assertEquals(OntologyIngestionException.Reason.MISSING_CODE, failure.reason());
        assertTrue(!failure.getMessage().contains("SecretName"));
    }

    @Test
    void rejectsDuplicateCode() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> loader.load(json("["
                        + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\"},"
                        + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\"}]")));
        assertEquals(OntologyIngestionException.Reason.DUPLICATE_CODE, failure.reason());
        assertTrue(failure.getMessage().contains("ENT-001"));
    }

    @Test
    void rejectsFreeTextInCodedField() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> loader.load(json("[{\"code\":\"Real Name Here\",\"slot\":\"SLOT-00\"}]")));
        assertEquals(OntologyIngestionException.Reason.FREE_TEXT_IN_CODED_FIELD, failure.reason());
    }

    @Test
    void slotQueryIsDeterministic() {
        OntologyRegistry registry = loader.load(json("["
                + "{\"code\":\"ENT-003\",\"slot\":\"SLOT-01\"},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\"},"
                + "{\"code\":\"ENT-002\",\"slot\":\"SLOT-01\"}]"));
        List<OntologyEntity> members = registry.findBySlot("SLOT-01");
        assertEquals(3, members.size());
        assertEquals("ENT-001", members.get(0).code());
        assertEquals("ENT-002", members.get(1).code());
        assertEquals("ENT-003", members.get(2).code());
    }

    @Test
    void reingestionIsIdempotent() {
        String body = "[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\"},"
                + "{\"code\":\"ENT-002\",\"slot\":\"SLOT-00\"}]";
        OntologyRegistry first = loader.load(json(body));
        OntologyRegistry second = loader.load(json(body));
        assertEquals(first.size(), second.size());
        assertEquals(first.all(), second.all());
        assertEquals(first.findBySlot("SLOT-00"), second.findBySlot("SLOT-00"));
    }
}
