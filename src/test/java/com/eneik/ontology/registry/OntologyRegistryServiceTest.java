package com.eneik.ontology.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class OntologyRegistryServiceTest {

    @Test
    void reloadIsIdempotent() {
        OntologyRegistryService service = new OntologyRegistryService();
        int firstSize = service.registry().size();
        List<String> firstCodes = service.registry().codes();

        service.reload();
        service.reload();

        assertEquals(firstSize, service.registry().size());
        assertEquals(firstCodes, service.registry().codes());
    }

    @Test
    void slotQueryIsDeterministic() {
        OntologyRegistryService service = new OntologyRegistryService();
        List<OntologyEntity> first = service.bySlot("SLOT-00");
        List<OntologyEntity> second = service.bySlot("SLOT-00");
        assertEquals(first, second);
    }
}
