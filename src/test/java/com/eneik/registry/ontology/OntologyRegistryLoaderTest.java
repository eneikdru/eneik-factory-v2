package com.eneik.registry.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OntologyRegistryLoaderTest {

    private final OntologyRegistryLoader loader = new OntologyRegistryLoader();

    @Test
    void loadsCatalogueWithUniqueCodesBoundToSlots() throws Exception {
        Path catalogue = Paths.get("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
        assertTrue(Files.exists(catalogue), "catalogue must exist at " + catalogue);

        OntologyRegistry registry = loader.load(catalogue);

        assertEquals(86, registry.size(), "catalogue must yield exactly 86 records");
        List<String> codes = registry.allCodes();
        assertEquals(86, codes.size());
        assertEquals("ENT-001", codes.get(0));
        assertEquals("ENT-086", codes.get(codes.size() - 1));

        for (String code : codes) {
            OntologyEntity entity = registry.getByCode(code);
            assertNotNull(entity, "missing entity for " + code);
            assertTrue(entity.getSlot().matches("SLOT-\\d{2}"), "bad slot for " + code);
            int slotNumber = Integer.parseInt(entity.getSlot().substring(5));
            assertTrue(slotNumber >= 0 && slotNumber <= 12, "slot out of range for " + code);
        }
    }

    @Test
    void slotLookupIsDeterministicAndCodeOrdered() throws Exception {
        OntologyRegistry registry = loader.load(Paths.get("docs/factory-2.0/ONTOLOGY_ENTITIES.json"));

        for (String slot : registry.allSlots()) {
            List<String> codes = registry.codesForSlot(slot);
            List<String> sorted = new java.util.ArrayList<>(codes);
            sorted.sort(String::compareTo);
            assertEquals(sorted, codes, "slot " + slot + " must be code-ordered");
        }
    }

    @Test
    void ingestionIsIdempotent() throws Exception {
        Path catalogue = Paths.get("docs/factory-2.0/ONTOLOGY_ENTITIES.json");
        OntologyRegistry first = loader.load(catalogue);
        OntologyRegistry second = loader.load(catalogue);

        assertEquals(first.size(), second.size());
        assertEquals(first.allCodes(), second.allCodes());
        for (String slot : first.allSlots()) {
            assertEquals(first.codesForSlot(slot), second.codesForSlot(slot));
        }
    }

    @Test
    void missingCodeFailsWithMachineReadableError() throws Exception {
        String json = "[{\"slot\":\"SLOT-00\"}]";
        OntologyRegistryException ex = assertThrows(OntologyRegistryException.class, () -> load(json));
        assertEquals(OntologyRegistryException.Reason.MISSING_CODE, ex.getReason());
        assertFalse(ex.getMessage().contains(" "), "message must not carry free text");
    }

    @Test
    void duplicateCodeFails() throws Exception {
        String json = "[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\"},{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\"}]";
        OntologyRegistryException ex = assertThrows(OntologyRegistryException.class, () -> load(json));
        assertEquals(OntologyRegistryException.Reason.DUPLICATE_CODE, ex.getReason());
        assertEquals("ENT-001", ex.getCode());
    }

    @Test
    void freeTextInCodedFieldFailsWithoutLeakingName() throws Exception {
        String json = "[{\"code\":\"ENT-001\",\"slot\":\"some real name\"}]";
        OntologyRegistryException ex = assertThrows(OntologyRegistryException.class, () -> load(json));
        assertEquals(OntologyRegistryException.Reason.FREE_TEXT_IN_CODED_FIELD, ex.getReason());
        assertFalse(ex.getMessage().contains("some real name"), "real name must never appear in the error");
    }

    @Test
    void invalidCodeShapeFails() throws Exception {
        String json = "[{\"code\":\"ENT-1\",\"slot\":\"SLOT-00\"}]";
        OntologyRegistryException ex = assertThrows(OntologyRegistryException.class, () -> load(json));
        assertEquals(OntologyRegistryException.Reason.INVALID_CODE, ex.getReason());
    }

    private OntologyRegistry load(String json) throws Exception {
        try (InputStream in = new java.io.ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            return new OntologyRegistryLoader(new ObjectMapper()).load(in);
        }
    }
}
