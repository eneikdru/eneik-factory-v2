package com.eneik.registry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only HTTP surface over the coded entity registry. */
@RestController
@RequestMapping("/api/registry")
public class CodedEntityLookupController {

    private final CodedEntityLookupService service;

    public CodedEntityLookupController(CodedEntityLookupService service) {
        this.service = service;
    }

    @GetMapping("/codes/{code}")
    public ResponseEntity<Map<String, Object>> resolveCode(@PathVariable String code) {
        CodedEntity entity = service.resolveCode(code);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", entity.getCode());
        body.put("slot", entity.getSlot());
        body.put("metadata", entity.getMetadata());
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

    @ExceptionHandler(RegistryException.class)
    public ResponseEntity<Map<String, Object>> handleRegistryException(RegistryException e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", e.getErrorCode());
        return ResponseEntity.status(e.getHttpStatus()).body(body);
    }
}
