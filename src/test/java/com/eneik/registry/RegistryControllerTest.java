package com.eneik.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class RegistryControllerTest {

    private static RegistryController controller() {
        RegistryLookupService service = RegistryLookupService.fromLines(List.of(
                "ENT-042\tSLOT-ALPHA\tT3\t5.0\t8.0",
                "ENT-043\tSLOT-ALPHA\tT2\t2.5\t4.0"));
        return new RegistryController(service);
    }

    @Test
    void codeResponseCarriesNoRealNameField() {
        ResponseEntity<Map<String, Object>> response = controller().resolveCode("ENT-042");
        assertEquals(HttpStatus.OK, response.getStatusCode());
        Map<String, Object> body = response.getBody();
        assertEquals("ENT-042", body.get("code"));
        assertEquals("SLOT-ALPHA", body.get("slot"));
        assertFalse(body.containsKey("name"));
        assertFalse(body.containsKey("realName"));
    }

    @Test
    void slotResponseCarriesNoDerivedNameField() {
        ResponseEntity<Map<String, Object>> response = controller().resolveSlot("SLOT-ALPHA");
        assertEquals(HttpStatus.OK, response.getStatusCode());
        Map<String, Object> body = response.getBody();
        assertEquals(List.of("ENT-042", "ENT-043"), body.get("codes"));
        assertFalse(body.containsKey("name"));
        assertFalse(body.containsKey("realName"));
    }

    @Test
    void unknownCodeReturnsCoded404() {
        RegistryLookupException failure = new RegistryLookupException(RegistryErrorCode.UNKNOWN_CODE);
        ResponseEntity<Map<String, Object>> response = controller().handleLookupFailure(failure);
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals("REG-404-UNKNOWN-CODE", response.getBody().get("error"));
        assertTrue(response.getBody().size() == 1);
    }

    @Test
    void malformedCodeReturnsCoded400() {
        RegistryLookupException failure = new RegistryLookupException(RegistryErrorCode.MALFORMED_CODE);
        ResponseEntity<Map<String, Object>> response = controller().handleLookupFailure(failure);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("REG-400-MALFORMED-CODE", response.getBody().get("error"));
    }
}
