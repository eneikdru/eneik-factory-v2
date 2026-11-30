package com.example.registry;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OntologyCatalogueLoaderTest {

    private final OntologyCatalogueLoader loader = new OntologyCatalogueLoader();

    private static InputStream json(String body) {
        return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void loadsValidCatalogueWithUniqueCodesAndSlots() {
        String body = "["
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\",\"tier\":\"T3\"},"
                + "{\"code\":\"ENT-002\",\"slot\":\"SLOT-01\",\"tier\":\"T2\"},"
                + "{\"code\":\"ENT-003\",\"slot\":\"SLOT-12\",\"tier\":\"T1\"}"
                + "]";

        List<OntologyEntity> entities = loader.load(json(body));

        assertEquals(3, entities.size());
        Set<String> codes = new HashSet<>();
        for (OntologyEntity e : entities) {
            assertTrue(codes.add(e.getCode()), "codes must be unique");
            assertTrue(e.getSlot().startsWith("SLOT-"));
        }
    }

    @Test
    void rejectsMissingCodeWithoutEchoingName() {
        String body = "[{\"slot\":\"SLOT-00\",\"tier\":\"T3\"}]";

        OntologyCatalogueException ex = assertThrows(OntologyCatalogueException.class,
                () -> loader.load(json(body)));

        assertEquals(OntologyCatalogueException.Reason.MISSING_CODE, ex.getReason());
        assertEquals(0, ex.getFileOffset());
        assertFalse(ex.getMessage().contains("SLOT-00"), "message must not echo field values");
    }

    @Test
    void rejectsDuplicateCode() {
        String body = "["
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\",\"tier\":\"T3\"},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"tier\":\"T2\"}"
                + "]";

        OntologyCatalogueException ex = assertThrows(OntologyCatalogueException.class,
                () -> loader.load(json(body)));

        assertEquals(OntologyCatalogueException.Reason.DUPLICATE_CODE, ex.getReason());
        assertEquals("ENT-001", ex.getEntityCode());
    }

    @Test
    void rejectsFreeTextInCodedFieldWithoutEchoingIt() {
        String body = "[{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\",\"tier\":\"Secret Real Name\"}]";

        OntologyCatalogueException ex = assertThrows(OntologyCatalogueException.class,
                () -> loader.load(json(body)));

        assertEquals(OntologyCatalogueException.Reason.FREE_TEXT_IN_CODED_FIELD, ex.getReason());
        assertFalse(ex.getMessage().contains("Secret"), "free text must never be echoed");
    }

    @Test
    void rejectsInvalidSlot() {
        String body = "[{\"code\":\"ENT-001\",\"slot\":\"SLOT-99\",\"tier\":\"T3\"}]";

        OntologyCatalogueException ex = assertThrows(OntologyCatalogueException.class,
                () -> loader.load(json(body)));

        assertEquals(OntologyCatalogueException.Reason.INVALID_SLOT, ex.getReason());
    }

    @Test
    void ingestionIsIdempotentAndDeterministic() {
        String body = "["
                + "{\"code\":\"ENT-002\",\"slot\":\"SLOT-01\",\"tier\":\"T2\"},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-01\",\"tier\":\"T3\"}"
                + "]";

        OntologyRegistry first = OntologyRegistry.from(loader.load(json(body)));
        OntologyRegistry second = OntologyRegistry.from(loader.load(json(body)));

        assertEquals(first.size(), second.size());
        assertEquals(List.of("ENT-001", "ENT-002"), first.codesForSlot("SLOT-01"));
        assertEquals(first.codesForSlot("SLOT-01"), second.codesForSlot("SLOT-01"));
    }
}
