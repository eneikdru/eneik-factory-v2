package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class OntologyCatalogueParserTest {

    private static final String VALID_CATALOGUE = """
            {
              "entities": [
                { "code": "ENT-001", "slot": "SLOT-00" },
                { "code": "ENT-002", "slot": "SLOT-01" },
                { "code": "ENT-003", "slot": "SLOT-01" }
              ]
            }
            """;

    @Test
    void parsesValidCatalogueIntoCodeBoundRecords() {
        List<EntityRecord> records = OntologyCatalogueParser.parse(VALID_CATALOGUE);
        assertEquals(3, records.size());
        assertEquals("ENT-001", records.get(0).getCode());
        assertEquals("SLOT-00", records.get(0).getSlot());
    }

    @Test
    void rejectsMissingCodeWithOffsetOnly() {
        String json = "{ \"entities\": [ { \"slot\": \"SLOT-00\" } ] }";
        RegistryException ex = assertThrows(RegistryException.class, () -> OntologyCatalogueParser.parse(json));
        assertEquals(RegistryError.MISSING_CODE, ex.getError());
        assertTrue(ex.getMessage().contains("offset=entry:1"));
    }

    @Test
    void rejectsDuplicateCode() {
        String json = "{ \"entities\": [ { \"code\": \"ENT-001\", \"slot\": \"SLOT-00\" }, "
                + "{ \"code\": \"ENT-001\", \"slot\": \"SLOT-01\" } ] }";
        RegistryException ex = assertThrows(RegistryException.class, () -> OntologyCatalogueParser.parse(json));
        assertEquals(RegistryError.DUPLICATE_CODE, ex.getError());
        assertEquals("code=ENT-001", ex.getLocator());
    }

    @Test
    void rejectsFreeTextInCodedField() {
        String json = "{ \"entities\": [ { \"code\": \"Customer Account\", \"slot\": \"SLOT-00\" } ] }";
        RegistryException ex = assertThrows(RegistryException.class, () -> OntologyCatalogueParser.parse(json));
        assertEquals(RegistryError.INVALID_CODE, ex.getError());
    }

    @Test
    void rejectsInvalidSlot() {
        String json = "{ \"entities\": [ { \"code\": \"ENT-001\", \"slot\": \"billing\" } ] }";
        RegistryException ex = assertThrows(RegistryException.class, () -> OntologyCatalogueParser.parse(json));
        assertEquals(RegistryError.INVALID_SLOT, ex.getError());
        assertEquals("code=ENT-001", ex.getLocator());
    }

    @Test
    void rejectsEmptyCatalogue() {
        RegistryException ex = assertThrows(RegistryException.class, () -> OntologyCatalogueParser.parse(""));
        assertEquals(RegistryError.EMPTY_CATALOGUE, ex.getError());
    }
}
