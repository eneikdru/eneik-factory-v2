package com.example.registry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only coded registry API. Errors are coded identifiers only. */
@RestController
@RequestMapping("/api/registry")
public class EntityRegistryController {

    private static final String CODE_PATTERN = "^ENT-[0-9]{3}$";
    private static final String SLOT_PATTERN = "^SLOT-[A-Z0-9-]+$";

    private final EntityRegistryService service;

    public EntityRegistryController(EntityRegistryService service) {
        this.service = service;
    }

    @GetMapping("/codes/{code}")
    public ResponseEntity<Map<String, Object>> resolveCode(@PathVariable String code) {
        if (code == null || !code.matches(CODE_PATTERN)) {
            return codedError(HttpStatus.BAD_REQUEST, "ERR_REGISTRY_MALFORMED_CODE");
        }
        Optional<EntityRecord> record = service.resolveCode(code);
        if (record.isEmpty()) {
            return codedError(HttpStatus.NOT_FOUND, "ERR_REGISTRY_UNKNOWN_CODE");
        }
        EntityRecord r = record.get();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", r.code());
        body.put("slot", r.slot());
        body.put("tier", r.tier());
        body.put("base_weight", r.baseWeight());
        body.put("max_weight", r.maxWeight());
        body.put("metadata", r.metadata());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/slots/{slot}")
    public ResponseEntity<Map<String, Object>> resolveSlot(@PathVariable String slot) {
        if (slot == null || !slot.matches(SLOT_PATTERN)) {
            return codedError(HttpStatus.BAD_REQUEST, "ERR_REGISTRY_MALFORMED_SLOT");
        }
        Optional<List<String>> codes = service.resolveSlot(slot);
        if (codes.isEmpty()) {
            return codedError(HttpStatus.NOT_FOUND, "ERR_REGISTRY_UNKNOWN_SLOT");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("slot", slot);
        body.put("codes", codes.get());
        return ResponseEntity.ok(body);
    }

    private static ResponseEntity<Map<String, Object>> codedError(HttpStatus status, String errorId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", errorId);
        return ResponseEntity.status(status).body(body);
    }
}
