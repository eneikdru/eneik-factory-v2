package com.eneik.registry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only HTTP surface for the coded entity registry.
 *
 * <p>Response bodies are built field by field from coded values only. There is no
 * serialization of a domain object that could later grow a real-name field, so the
 * response shape is fixed at the boundary.
 */
@RestController
@RequestMapping("/api/registry")
public class RegistryController {

    private final RegistryLookupService service;

    public RegistryController(RegistryLookupService service) {
        this.service = service;
    }

    @GetMapping("/codes/{code}")
    public ResponseEntity<Map<String, Object>> resolveCode(@PathVariable String code) {
        RegistryEntry entry = service.resolveCode(code);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", entry.code());
        body.put("slot", entry.slot());
        body.put("kind", entry.kind());
        body.put("baseWeight", entry.baseWeight());
        body.put("maxWeight", entry.maxWeight());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/slots/{slot}")
    public ResponseEntity<Map<String, Object>> resolveSlot(@PathVariable String slot) {
        List<String> codes = service.resolveSlot(slot);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("slot", slot);
        body.put("codes", codes);
        return ResponseEntity.ok(body);
    }

    @ExceptionHandler(RegistryLookupException.class)
    public ResponseEntity<Map<String, Object>> handleLookupFailure(RegistryLookupException failure) {
        RegistryErrorCode errorCode = failure.errorCode();
        HttpStatus status = errorCode.name().startsWith("MALFORMED") ? HttpStatus.BAD_REQUEST : HttpStatus.NOT_FOUND;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", errorCode.identifier());
        return ResponseEntity.status(status).body(body);
    }
}
