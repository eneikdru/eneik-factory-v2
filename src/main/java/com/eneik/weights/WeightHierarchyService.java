package com.eneik.weights;

import com.eneik.weights.WeightInspectorController.EntityView;
import com.eneik.weights.WeightInspectorController.TierHierarchyResponse;
import com.eneik.weights.WeightInspectorController.TierView;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Provides the tier hierarchy for the weight inspector.
 *
 * <p>Tier semantics: T3 (base 5.0, ceiling 8.0) outranks T2 (base 2.5, ceiling 4.0), which
 * outranks T1 (base 1.0, hard ceiling 1.5). Effective weight is the base weight clamped to the
 * tier ceiling; the inspector renders these values so a reviewer can confirm the ordering.
 */
@Service
public class WeightHierarchyService {

  private static final List<TierDefinition> TIERS =
      List.of(
          new TierDefinition("T3", 5.0, 8.0),
          new TierDefinition("T2", 2.5, 4.0),
          new TierDefinition("T1", 1.0, 1.5));

  public TierHierarchyResponse hierarchy(String tierFilter) {
    List<TierView> views = new ArrayList<>();
    for (TierDefinition tier : TIERS) {
      if (tierFilter != null && !tierFilter.isBlank() && !tier.id().equals(tierFilter)) {
        continue;
      }
      views.add(new TierView(tier.id(), tier.ceiling(), entitiesFor(tier)));
    }
    return new TierHierarchyResponse(views);
  }

  private List<EntityView> entitiesFor(TierDefinition tier) {
    // Placeholder entity set for the slice: one representative entity per tier, with the
    // effective weight clamped to the tier ceiling. Real entity data is a follow-up slice.
    double effective = Math.min(tier.baseWeight(), tier.ceiling());
    return List.of(new EntityView("ENT-" + tier.id(), effective));
  }

  private record TierDefinition(String id, double baseWeight, double ceiling) {}
}
