package com.eneik.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Registry resolving coded entities ({@code ENT-001}..{@code ENT-086}) and their
 * slots ({@code SLOT-00}..{@code SLOT-12}).
 *
 * <p>The catalog is built once at construction into an unmodifiable map, so every
 * concurrent reader observes the same immutable {@link CodedEntity} instances.
 * Lookup by an unknown code returns {@link Optional#empty()} rather than throwing
 * or returning {@code null}.
 */
public final class EntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private final Map<String, CodedEntity> byCode;

    public EntityRegistry() {
        this.byCode = Collections.unmodifiableMap(buildCatalog());
    }

    /**
     * Resolves a coded entity id. Returns empty for unknown or malformed ids.
     */
    public Optional<CodedEntity> resolve(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byCode.get(code));
    }

    /**
     * All resolvable coded ids, in ascending code order.
     */
    public Set<String> codes() {
        return byCode.keySet();
    }

    public int size() {
        return byCode.size();
    }

    public static String entityCode(int ordinal) {
        if (ordinal < 1 || ordinal > ENTITY_COUNT) {
            throw new IllegalArgumentException("ordinal out of range: " + ordinal);
        }
        return String.format("ENT-%03d", ordinal);
    }

    public static String slotCode(int index) {
        if (index < 0 || index >= SLOT_COUNT) {
            throw new IllegalArgumentException("slot index out of range: " + index);
        }
        return String.format("SLOT-%02d", index);
    }

    private static Map<String, CodedEntity> buildCatalog() {
        Map<String, CodedEntity> catalog = new TreeMap<>();
        for (int ordinal = 1; ordinal <= ENTITY_COUNT; ordinal++) {
            String code = entityCode(ordinal);
            String slot = slotCode((ordinal - 1) % SLOT_COUNT);
            Tier tier = tierFor(ordinal);
            catalog.put(code, new CodedEntity(code, slot, tier, tier.baseWeight(), tier.weightCeiling()));
        }
        return new LinkedHashMap<>(catalog);
    }

    /**
     * Deterministic tier assignment: the most recent third is T3, the middle third
     * is T2, and the classical floor is T1.
     */
    private static Tier tierFor(int ordinal) {
        if (ordinal > 57) {
            return Tier.T3;
        }
        if (ordinal > 28) {
            return Tier.T2;
        }
        return Tier.T1;
    }
}
