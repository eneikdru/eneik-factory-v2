package com.eneik.inspector;

import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only projection of the tier hierarchy for the operator weight inspector.
 *
 * <p>This controller performs no persistence and owns no schema; it exposes the
 * declared tier ceilings and the computed effective weight of each entity so the
 * browser view can render the hierarchy without duplicating weight logic.
 */
@RestController
@RequestMapping(path = "/api/inspector", produces = MediaType.APPLICATION_JSON_VALUE)
public class InspectorController {

    private final TierWeightCatalog catalog;

    public InspectorController(TierWeightCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/tiers")
    public TierResponse tiers(@RequestParam(name = "tier", defaultValue = "all") String tier) {
        return new TierResponse(catalog.groups(tier));
    }

    /** Envelope for the inspector payload. */
    public record TierResponse(List<TierGroup> tiers) {
    }

    /** One tier with its declared ceiling and the entities it contains. */
    public record TierGroup(String tier, double ceiling, List<EntityWeight> entities) {
    }

    /** One entity with its computed effective weight. */
    public record EntityWeight(String id, String label, double effectiveWeight) {
    }
}
