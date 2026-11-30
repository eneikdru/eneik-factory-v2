package com.eneik.factory.registry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Test-scope registry enforcing unique, non-blank entity codes. */
final class WeightedEntityRegistry {

    private final Map<String, WeightedEntity> byCode = new LinkedHashMap<>();

    void register(WeightedEntity entity) {
        if (entity.code() == null || entity.code().isBlank()) {
            throw new IllegalArgumentException("entity code must not be blank");
        }
        if (byCode.containsKey(entity.code())) {
            throw new IllegalArgumentException("duplicate entity code: " + entity.code());
        }
        byCode.put(entity.code(), entity);
    }

    List<WeightedEntity> all() {
        return new ArrayList<>(byCode.values());
    }
}
