package com.eneik.registry.api;

import com.eneik.registry.domain.CodedEntity;
import com.eneik.registry.domain.ResolutionResult;
import com.eneik.registry.service.CodedEntityRegistry;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only HTTP surface for coded entity resolution.
 *
 * <p>Response bodies contain only coded fields: entityId, slotId, tier and the
 * tier-derived weights. No personal or real-name field is ever serialized.
 */
@RestController
@RequestMapping("/api/registry")
public class RegistryController {

    private final CodedEntityRegistry registry;

    public RegistryController(CodedEntityRegistry registry) {
        this.registry = registry;
    }

    @GetMapping("/entities/{codedId}")
    public ResponseEntity<Map<String, Object>> resolve(@PathVariable String codedId) {
        ResolutionResult result = registry.resolve(codedId);
        if (!result.isFound()) {
            return ResponseEntity.status(404)
                    .body(Map.of("requestedId", result.requestedId(), "found", false));
        }
        CodedEntity entity = result.entity().orElseThrow();
        return ResponseEntity.ok(Map.of(
                "entityId", entity.entityId(),
                "slotId", entity.slotId(),
                "tier", entity.tier().name(),
                "baseWeight", entity.baseWeight(),
                "ceilingWeight", entity.ceilingWeight(),
                "found", true));
    }
}
