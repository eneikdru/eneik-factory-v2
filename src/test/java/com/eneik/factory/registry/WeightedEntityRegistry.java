package com.eneik.factory.registry;

import java.util.ArrayList;
import java.util.List;

/** Minimal test-support registry used by the falsification suite. */
public final class WeightedEntityRegistry {

    private final List<String> entityIds;

    public WeightedEntityRegistry(List<String> entityIds) {
        this.entityIds = new ArrayList<>(entityIds);
    }

    public int size() {
        return entityIds.size();
    }
}
