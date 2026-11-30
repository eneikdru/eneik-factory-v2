package com.example.registry;

import java.util.List;

/** Storage port for the tiered weight metadata model. */
public interface WeightModelRepository {

    /** Reads every row of the single tier table. */
    List<WeightTier> loadTiers();

    /** Reads every registered entity's weight row. */
    List<EntityWeightRow> loadEntityWeights();
}
