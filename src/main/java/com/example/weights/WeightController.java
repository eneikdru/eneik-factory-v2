package com.example.weights;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only endpoint exposing the tier hierarchy with computed effective weights.
 *
 * <p>Contract documented in docs/architecture/api-contract-weights.md.
 */
@RestController
@RequestMapping("/api/weights")
public class WeightController {

  private static final double T3_BASE = 5.0;
  private static final double T3_CEILING = 8.0;
  private static final double T2_BASE = 2.5;
  private static final double T2_CEILING = 4.0;
  private static final double T1_BASE = 1.0;
  private static final double T1_CEILING = 1.5;

  @GetMapping
  public WeightResponse getWeights(@RequestParam(name = "tier", required = false) String tier) {
    List<Tier> all = List.of(
        new Tier("T3", "T3 — Modern", T3_CEILING, List.of(
            new Entity("ENT-001", "ENT-001", T3_BASE, clamp(T3_BASE, T3_CEILING)),
            new Entity("ENT-002", "ENT-002", T3_BASE, clamp(T3_BASE, T3_CEILING)))),
        new Tier("T2", "T2 — Transitional", T2_CEILING, List.of(
            new Entity("ENT-010", "ENT-010", T2_BASE, clamp(T2_BASE, T2_CEILING)),
            new Entity("ENT-011", "ENT-011", T2_BASE, clamp(T2_BASE, T2_CEILING)))),
        new Tier("T1", "T1 — Classical", T1_CEILING, List.of(
            new Entity("ENT-020", "ENT-020", T1_BASE, clamp(T1_BASE, T1_CEILING)),
            new Entity("ENT-021", "ENT-021", T1_BASE, clamp(T1_BASE, T1_CEILING)))));

    List<Tier> filtered = (tier == null || tier.isBlank())
        ? all
        : all.stream().filter(t -> t.id().equals(tier)).toList();

    return new WeightResponse(filtered);
  }

  private static double clamp(double value, double ceiling) {
    return Math.min(value, ceiling);
  }

  public record Entity(String id, String label, double baseWeight, double effectiveWeight) {}

  public record Tier(String id, String label, double ceiling, List<Entity> entities) {}

  public record WeightResponse(List<Tier> tiers) {}
}
