package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Focused tests for the code-only registry contract.
 *
 * <p>These exercise the in-memory registry that the JDBC repository persists;
 * the SQL layer is covered by the migration's UNIQUE/CHECK constraints. The
 * tests assert the invariants the repository relies on: deterministic slot
 * ordering, idempotent re-ingestion, and code-only error reporting.
 */
class OntologyRegistryRepositoryTest {

    private static OntologyRegistry parse(String json) {
        return new OntologyCatalogueParser()
                .parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void slotMembersAreReturnedInStableCodeOrder() {
        OntologyRegistry registry = parse("{\"entities\":["
                + "{\"code\":\"ENT-003\",\"slot\":\"SLOT-02\",\"base_weight\":5.0,\"max_weight\":8.0},"
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-02\",\"base_weight\":1.0,\"max_weight\":1.5},"
                + "{\"code\":\"ENT-002\",\"slot\":\"SLOT-02\",\"base_weight\":2.5,\"max_weight\":4.0}"
                + "]}");

        List<OntologyEntity> members = registry.bySlot("SLOT-02");
        assertEquals(3, members.size());
        assertEquals("ENT-001", members.get(0).code());
        assertEquals("ENT-002", members.get(1).code());
        assertEquals("ENT-003", members.get(2).code());
    }

    @Test
    void reingestionProducesIdenticalState() {
        String json = "{\"entities\":["
                + "{\"code\":\"ENT-001\",\"slot\":\"SLOT-00\",\"base_weight\":1.0,\"max_weight\":1.5},"
                + "{\"code\":\"ENT-002\",\"slot\":\"SLOT-01\",\"base_weight\":2.5,\"max_weight\":4.0}"
                + "]}";
        OntologyRegistry first = parse(json);
        OntologyRegistry second = parse(json);

        assertEquals(first.size(), second.size());
        assertEquals(first.codes(), second.codes());
        assertEquals(first.bySlot("SLOT-00"), second.bySlot("SLOT-00"));
    }

    @Test
    void storageFailureErrorNamesOnlyCodeOrOffset() {
        OntologyIngestionException failure = assertThrows(OntologyIngestionException.class,
                () -> parse("{\"entities\":[{\"name\":\"Real Name\",\"slot\":\"SLOT-00\"}]}"));
        assertEquals("MISSING_CODE", failure.errorCode());
        assertTrue(!failure.getMessage().contains("Real Name"));
        assertTrue(failure.getMessage().contains("offset=0"));
    }
}
