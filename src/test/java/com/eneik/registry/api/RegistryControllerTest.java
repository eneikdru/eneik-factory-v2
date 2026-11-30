package com.eneik.registry.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.eneik.registry.service.CodedEntityRegistry;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

class RegistryControllerTest {

    private final RegistryController controller = new RegistryController(new CodedEntityRegistry());

    @Test
    void returnsCodedFieldsOnlyForKnownId() {
        ResponseEntity<Map<String, Object>> response = controller.resolve("ENT-042");
        assertEquals(200, response.getStatusCodeValue());
        Map<String, Object> body = response.getBody();
        assertTrue((Boolean) body.get("found"));
        assertEquals("ENT-042", body.get("entityId"));
        assertEquals("SLOT-02", body.get("slotId"));
        assertEquals("T3", body.get("tier"));
        assertEquals(5.0d, ((Number) body.get("baseWeight")).doubleValue(), 0.0d);
        assertEquals(8.0d, ((Number) body.get("ceilingWeight")).doubleValue(), 0.0d);
        assertFalse(body.containsKey("name"));
        assertFalse(body.containsKey("realName"));
        assertFalse(body.containsKey("personName"));
    }

    @Test
    void returnsNotFoundForUnknownId() {
        ResponseEntity<Map<String, Object>> response = controller.resolve("ENT-999");
        assertEquals(404, response.getStatusCodeValue());
        Map<String, Object> body = response.getBody();
        assertFalse((Boolean) body.get("found"));
        assertEquals("ENT-999", body.get("requestedId"));
    }
}
