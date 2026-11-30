package com.eneik.factory.ontology;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OntologyValidatorTest {

    private static final String RESOURCE = "/ontology/entity-ontology.json";

    private final ObjectMapper mapper = new ObjectMapper();
    private final OntologyValidator validator = new OntologyValidator(mapper);

    private InputStream resource() {
        InputStream in = getClass().getResourceAsStream(RESOURCE);
        if (in == null) {
            throw new IllegalStateException("missing test resource: " + RESOURCE);
        }
        return in;
    }

    @Test
    void committedOntologyHasExactEntityAndSlotSets() throws Exception {
        OntologyValidator.OntologyDocument doc = validator.validate(resource());
        assertEquals(86, doc.entityIds().size());
        assertEquals(13, doc.slotIds().size());
        for (int i = 1; i <= 86; i++) {
            assertTrue(doc.entityIds().contains(String.format("ENT-%03d", i)), "missing ENT-" + i);
        }
        for (int i = 0; i < 13; i++) {
            assertTrue(doc.slotIds().contains(String.format("SLOT-%02d", i)), "missing SLOT-" + i);
        }
    }

    @Test
    void malformedFileMissingOneEntityIdFailsNamingTheMissingId() throws Exception {
        String original = new String(resource().readAllBytes(), StandardCharsets.UTF_8);
        String malformed = original.replaceFirst(
                "\\{\\s*\"id\":\\s*\"ENT-042\"[^}]*\\},", "");
        assertTrue(!malformed.equals(original), "fixture mutation must remove ENT-042");

        OntologyValidator.OntologyValidationException ex = assertThrows(
                OntologyValidator.OntologyValidationException.class,
                () -> validator.validate(new ByteArrayInputStream(malformed.getBytes(StandardCharsets.UTF_8))));
        assertTrue(ex.getMessage().contains("ENT-042"), "message must name the missing id: " + ex.getMessage());
    }

    @Test
    void blockedDigestIsRejected() throws Exception {
        String blocked = "ENT-001";
        OntologyValidator leakGuard = new OntologyValidator(mapper, Set.of(OntologyValidator.sha256(blocked)));
        OntologyValidator.OntologyValidationException ex = assertThrows(
                OntologyValidator.OntologyValidationException.class,
                () -> leakGuard.validate(resource()));
        assertTrue(ex.getMessage().contains("blocked digest"));
    }

    @Test
    void committedOntologyContainsNoBlockedDigests() throws Exception {
        Set<String> blocked = Set.of(
                OntologyValidator.sha256("placeholder"),
                OntologyValidator.sha256("TODO"));
        OntologyValidator leakGuard = new OntologyValidator(mapper, blocked);
        assertEquals(86, leakGuard.validate(resource()).entityIds().size());
    }
}
