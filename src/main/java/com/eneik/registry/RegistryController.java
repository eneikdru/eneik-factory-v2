package com.eneik.registry;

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
 * Read-only registry HTTP API.
 *
 * <p>Response bodies contain only coded metadata. There is no real-name field
 * in any DTO, so the leak guarantee holds at the backend layer.
 */
@RestController
@RequestMapping("/api/registry")
public class RegistryController {

    private final RegistryLookupService service;

    public RegistryController(RegistryLookupService service) {
        this.service = service;
    }

    @GetMapping("/codes/{code}")
    public Map<String, Object> resolveCode(@PathVariable String code) {
        EntityRecord record = service.resolveCode(code);
        return Map.of(
                "code", record.code(),
                "slot", record.slot(),
                "kind", record.kind(),
                "label", record.label());
    }

    @GetMapping("/slots/{slot}")
    public Map<String, Object> resolveSlot(@PathVariable String slot) {
        SlotRecord record = service.resolveSlot(slot);
        List<String> members = record.members();
        return Map.of(
                "slot", record.slot(),
                "baseWeight", record.baseWeight(),
                "maxWeight", record.maxWeight(),
                "members", members);
    }

    @ExceptionHandler(RegistryException.class)
    public ResponseEntity<Map<String, String>> handleRegistryException(RegistryException exception) {
        RegistryErrorCode code = exception.getErrorCode();
        HttpStatus status = switch (code) {
            case REGISTRY_CODE_MALFORMED, REGISTRY_SLOT_MALFORMED -> HttpStatus.BAD_REQUEST;
            case REGISTRY_CODE_NOT_FOUND, REGISTRY_SLOT_NOT_FOUND -> HttpStatus.NOT_FOUND;
        };
        return ResponseEntity.status(status).body(Map.of("error", code.name()));
    }
}
