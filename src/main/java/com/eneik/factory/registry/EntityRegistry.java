package com.eneik.factory.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry resolving coded entities (ENT-001..ENT-086) to slot, tier and weights.
 *
 * <p>The backing map is built once in the constructor and never mutated afterwards, so concurrent
 * readers observe identical immutable results. Lookups are keyed only by the rigid coded
 * identifier; there is no name-keyed path in this class.
 */
public final class EntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private final Map<String, CodedEntity> byCode;

    public EntityRegistry() {
        this.byCode = Collections.unmodifiableMap(build());
    }

    /**
     * Resolves a coded identifier. Unknown or null identifiers produce an explicit not-found
     * result rather than an exception.
     */
    public Resolution resolve(String code) {
        if (code == null) {
            return Resolution.notFound("null");
        }
        CodedEntity entity = byCode.get(code);
        if (entity == null) {
            return Resolution.notFound(code);
        }
        return Resolution.found(code, entity);
    }

    /** All resolvable coded identifiers, sorted ascending. */
    public Set<String> codes() {
        return Collections.unmodifiableSet(new TreeSet<>(byCode.keySet()));
    }

    public int size() {
        return byCode.size();
    }

    private static Map<String, CodedEntity> build() {
        Map<String, CodedEntity> map = new LinkedHashMap<>();
        for (int i = 1; i <= ENTITY_COUNT; i++) {
            String code = formatCode(i);
            String slot = formatSlot((i - 1) % SLOT_COUNT);
            Tier tier = tierFor(i);
            double base = tier.baseWeight();
            double effective = tier.clamp(base);
            map.put(code, new CodedEntity(code, slot, tier, base, effective));
        }
        return map;
    }

    static String formatCode(int index) {
        return String.format("ENT-%03d", index);
    }

    static String formatSlot(int index) {
        return String.format("SLOT-%02d", index);
    }

    /**
     * Deterministic tier assignment: the modern T3 layer covers the newest third of the range,
     * the transitional T2 layer the middle third, and the classical T1 floor the oldest third.
     */
    static Tier tierFor(int index) {
        Objects.requireNonNull(index, "index");
        if (index > 57) {
            return Tier.T3;
        }
        if (index > 28) {
            return Tier.T2;
        }
        return Tier.T1;
    }
}
