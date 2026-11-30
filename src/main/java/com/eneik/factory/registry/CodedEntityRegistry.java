package com.eneik.factory.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry resolving coded entities by coded identifier only.
 *
 * <p>The registry is loaded once with an immutable snapshot of ENT-001..ENT-086 and
 * exposes only read operations. Because the backing map is immutable and never
 * mutated after construction, concurrent readers always observe identical results.
 */
public final class CodedEntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private final Map<String, CodedEntity> byId;

    private CodedEntityRegistry(Map<String, CodedEntity> byId) {
        this.byId = Collections.unmodifiableMap(new LinkedHashMap<>(byId));
    }

    /**
     * Builds the canonical registry: ENT-001..ENT-086, each assigned a slot
     * SLOT-00..SLOT-12 and a tier with the tier's base weight and ceiling.
     */
    public static CodedEntityRegistry canonical() {
        Map<String, CodedEntity> map = new LinkedHashMap<>();
        for (int i = 1; i <= ENTITY_COUNT; i++) {
            String id = String.format("ENT-%03d", i);
            String slot = String.format("SLOT-%02d", (i - 1) % SLOT_COUNT);
            Tier tier = tierFor(i);
            map.put(id, new CodedEntity(id, slot, tier, tier.baseWeight(), tier.weightCeiling()));
        }
        return new CodedEntityRegistry(map);
    }

    /**
     * Deterministic tier assignment: the modern T3 layer takes the largest share,
     * the transitional T2 layer the middle share, and the classical T1 floor the rest.
     */
    private static Tier tierFor(int ordinal) {
        int bucket = ordinal % 10;
        if (bucket <= 4) {
            return Tier.T3;
        }
        if (bucket <= 7) {
            return Tier.T2;
        }
        return Tier.T1;
    }

    /**
     * Resolves a coded id. Unknown ids yield a not-found result, never an exception.
     */
    public EntityResolution resolve(String codedId) {
        if (codedId == null) {
            return EntityResolution.notFound();
        }
        CodedEntity entity = byId.get(codedId);
        return entity == null ? EntityResolution.notFound() : EntityResolution.found(entity);
    }

    /**
     * @return the exact set of resolvable coded ids, ENT-001..ENT-086.
     */
    public Set<String> resolvableIds() {
        return Collections.unmodifiableSet(new TreeSet<>(byId.keySet()));
    }

    public int size() {
        return byId.size();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CodedEntityRegistry)) {
            return false;
        }
        return byId.equals(((CodedEntityRegistry) other).byId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(byId);
    }
}
