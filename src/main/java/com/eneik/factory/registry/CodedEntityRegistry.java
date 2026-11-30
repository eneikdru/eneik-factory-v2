package com.eneik.factory.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry resolving coded entity identifiers to their slot, tier and weights.
 *
 * <p>Rigid designation (BARCAN-TAG-02): lookup is keyed only by coded identifiers
 * ({@code ENT-0NN}). The registry holds no personal or real name data and exposes no
 * accessor that could return one.
 *
 * <p>Thread safety: the backing map is built once at construction and never mutated
 * afterwards, so concurrent readers always observe identical immutable results.
 */
public final class CodedEntityRegistry {

    private final Map<String, CodedEntity> byId;

    public CodedEntityRegistry(List<CodedEntity> entities) {
        Objects.requireNonNull(entities, "entities");
        Map<String, CodedEntity> index = new LinkedHashMap<>();
        for (CodedEntity entity : entities) {
            Objects.requireNonNull(entity, "entity");
            CodedEntity previous = index.putIfAbsent(entity.entityId(), entity);
            if (previous != null) {
                throw new IllegalArgumentException("duplicate coded entity id: " + entity.entityId());
            }
        }
        this.byId = Collections.unmodifiableMap(index);
    }

    /**
     * Resolves a coded id. Never throws for an unknown id and never returns {@code null}.
     */
    public EntityResolution resolve(String codedId) {
        if (codedId == null) {
            return EntityResolution.notFound("");
        }
        CodedEntity entity = byId.get(codedId);
        return entity == null
                ? EntityResolution.notFound(codedId)
                : EntityResolution.found(codedId, entity);
    }

    /**
     * Returns the set of all resolvable coded ids, sorted for deterministic enumeration.
     */
    public Set<String> resolvableIds() {
        return Collections.unmodifiableSet(new TreeSet<>(byId.keySet()));
    }

    public int size() {
        return byId.size();
    }

    /**
     * Builds the canonical registry of ENT-001..ENT-086 across SLOT-00..SLOT-12.
     *
     * <p>Ids are assigned deterministically: entity {@code ENT-0NN} maps to
     * {@code SLOT-0(NN mod 13)}. Tier and weights follow the three-tier model from the
     * product brief: T3 base 5.0 / ceiling 8.0, T2 base 2.5 / ceiling 4.0,
     * T1 base 1.0 / ceiling 1.5.
     */
    public static CodedEntityRegistry canonical() {
        List<CodedEntity> entities = new ArrayList<>(86);
        for (int n = 1; n <= 86; n++) {
            String entityId = String.format("ENT-%03d", n);
            String slotId = String.format("SLOT-%02d", (n - 1) % 13);
            Tier tier = tierFor(n);
            entities.add(new CodedEntity(entityId, slotId, tier, tier.baseWeight(), tier.weightCeiling()));
        }
        return new CodedEntityRegistry(entities);
    }

    private static Tier tierFor(int n) {
        if (n <= 29) {
            return Tier.T3;
        }
        if (n <= 58) {
            return Tier.T2;
        }
        return Tier.T1;
    }
}
