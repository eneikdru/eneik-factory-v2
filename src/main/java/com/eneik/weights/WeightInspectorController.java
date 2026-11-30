package com.eneik.weights;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only API for the weight inspector UI.
 *
 * <p>Exposes the tier hierarchy (T3 &gt; T2 &gt; T1) with per-tier ceilings and per-entity
 * computed effective weights. This is the minimal contract required by the inspector slice.
 */
@RestController
@RequestMapping("/api/weights")
public class WeightInspectorController {

  private final WeightHierarchyService service;

  public WeightInspectorController(WeightHierarchyService service) {
    this.service = service;
  }

  @GetMapping("/tiers")
  public ResponseEntity<TierHierarchyResponse> tiers(
      @RequestParam(name = "tier", required = false) String tier) {
    return ResponseEntity.ok(service.hierarchy(tier));
  }

  /** Response DTO for the tier hierarchy. */
  public record TierHierarchyResponse(List<TierView> tiers) {}

  /** A single tier with its ceiling and entities. */
  public record TierView(String id, double ceiling, List<EntityView> entities) {}

  /** A single entity with its computed effective weight. */
  public record EntityView(String id, double effectiveWeight) {}
}
