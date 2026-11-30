package com.eneik.registry.service;

import com.eneik.registry.domain.CodedEntity;
import com.eneik.registry.domain.ResolutionResult;
import com.eneik.registry.domain.Tier;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Read-only registry resolving coded entity ids to immutable slot/tier/weight
 * records.
 *
 * <p>The backing map is built once at construction and never mutated afterwards,
 * so concurrent readers observe identical immutable results (idempotent reads).
 */
@Service
public class CodedEntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private final Map<String, CodedEntity> byId;

    public CodedEntityRegistry() {
        this.byId = Collections.unmodifiableMap(buildRegistry());
    }

    /**
     * Resolves a coded id. Unknown ids yield an explicit not-found result.
     */
    public ResolutionResult resolve(String codedId) {
        if (codedId == null) {
            return ResolutionResult.notFound("null");
        }
        CodedEntity entity = byId.get(codedId);
        if (entity == null) {
            return ResolutionResult.notFound(codedId);
        }
        return ResolutionResult.found(codedId, entity);
    }

    /**
     * All resolvable coded ids, in ascending order.
     */
    public Set<String> resolvableIds() {
        return Collections.unmodifiableSet(new TreeMap<>(byId).keySet());
    }

    private static Map<String, CodedEntity> buildRegistry() {
        Map<String, CodedEntity> map = new LinkedHashMap<>();
        for (int i = 1; i <= ENTITY_COUNT; i++) {
            String entityId = String.format("ENT-%03d", i);
            String slotId = String.format("SLOT-%02d", (i - 1) % SLOT_COUNT);
            Tier tier = tierFor(i);
            map.put(entityId, new CodedEntity(entityId, slotId, tier));
        }
        return map;
    }

    /**
     * Deterministic tier assignment: the modern T3 band is the upper third of
     * the coded range, T2 the middle third, T1 the classical floor.
     */
    private static Tier tierFor(int index) {
        int third = ENTITY_COUNT / 3;
        if (index > 2 * third) {
            return Tier.T3;
        }
        if (index > third) {
            return Tier.T2;
        }
        return Tier.T1;
    }
}
