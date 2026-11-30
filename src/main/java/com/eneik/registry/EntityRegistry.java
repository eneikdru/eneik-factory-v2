package com.eneik.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Registry service resolving coded entities and slots.
 *
 * <p>Resolution is keyed only by coded identifiers. The registry is immutable after construction,
 * so concurrent readers always observe identical results.
 */
public final class EntityRegistry {

    public static final int ENTITY_COUNT = 86;
    public static final int SLOT_COUNT = 13;

    private static final Pattern ENTITY_ID_PATTERN = Pattern.compile("ENT-[0-9]{3}");
    private static final Pattern SLOT_ID_PATTERN = Pattern.compile("SLOT-[0-9]{2}");

    private final Map<String, EntityRecord> byEntityId;
    private final Map<String, Set<String>> membersBySlotId;

    private EntityRegistry(Map<String, EntityRecord> byEntityId) {
        this.byEntityId = Collections.unmodifiableMap(new LinkedHashMap<>(byEntityId));
        Map<String, Set<String>> members = new TreeMap<>();
        for (EntityRecord record : this.byEntityId.values()) {
            members.computeIfAbsent(record.slotId(), key -> new TreeSet<>()).add(record.entityId());
        }
        Map<String, Set<String>> frozen = new TreeMap<>();
        for (Map.Entry<String, Set<String>> entry : members.entrySet()) {
            frozen.put(entry.getKey(), Collections.unmodifiableSet(new TreeSet<>(entry.getValue())));
        }
        this.membersBySlotId = Collections.unmodifiableMap(frozen);
    }

    /**
     * Builds the canonical registry covering ENT-001..ENT-086 across SLOT-00..SLOT-12.
     *
     * <p>Entities are distributed round-robin over the slots and assigned a tier by position:
     * the first third is T3, the second third T2, the remainder T1. Effective weight starts at the
     * tier base weight.
     */
    public static EntityRegistry canonical() {
        Map<String, EntityRecord> records = new LinkedHashMap<>();
        for (int index = 1; index <= ENTITY_COUNT; index++) {
            String entityId = formatEntityId(index);
            String slotId = formatSlotId((index - 1) % SLOT_COUNT);
            Tier tier = tierFor(index);
            records.put(entityId, new EntityRecord(entityId, slotId, tier, tier.baseWeight(), tier.baseWeight()));
        }
        return new EntityRegistry(records);
    }

    public static EntityRegistry of(Map<String, EntityRecord> records) {
        Objects.requireNonNull(records, "records");
        return new EntityRegistry(records);
    }

    /**
     * Resolves a coded entity id. Unknown ids yield a not-found result, never an exception.
     *
     * <p>A syntactically malformed id is rejected with a coded {@link RegistryException} carrying
     * {@link RegistryErrorCode#MALFORMED_CODE}; a well-formed but unregistered id yields a
     * not-found result.
     */
    public RegistryLookupResult lookup(String entityId) {
        Objects.requireNonNull(entityId, "entityId");
        if (!ENTITY_ID_PATTERN.matcher(entityId).matches()) {
            throw new RegistryException(RegistryErrorCode.MALFORMED_CODE, entityId);
        }
        EntityRecord record = byEntityId.get(entityId);
        if (record == null) {
            return RegistryLookupResult.notFound(entityId);
        }
        return RegistryLookupResult.found(entityId, record);
    }

    /**
     * Resolves a coded slot id to all of its member entity codes in stable ascending order.
     *
     * <p>A syntactically malformed slot id is rejected with a coded {@link RegistryException}
     * carrying {@link RegistryErrorCode#MALFORMED_CODE}; a well-formed but unregistered slot id is
     * rejected with {@link RegistryErrorCode#UNKNOWN_CODE}.
     */
    public SlotResolution resolveSlot(String slotId) {
        Objects.requireNonNull(slotId, "slotId");
        if (!SLOT_ID_PATTERN.matcher(slotId).matches()) {
            throw new RegistryException(RegistryErrorCode.MALFORMED_CODE, slotId);
        }
        Set<String> members = membersBySlotId.get(slotId);
        if (members == null) {
            throw new RegistryException(RegistryErrorCode.UNKNOWN_CODE, slotId);
        }
        return SlotResolution.of(slotId, members);
    }

    /**
     * Returns all registered slot ids in ascending order.
     */
    public Set<String> slotIds() {
        return Collections.unmodifiableSet(new TreeSet<>(membersBySlotId.keySet()));
    }

    /**
     * Returns all resolvable coded entity ids in ascending order.
     */
    public Set<String> entityIds() {
        return Collections.unmodifiableSet(new TreeSet<>(byEntityId.keySet()));
    }

    public static String formatEntityId(int index) {
        if (index < 1 || index > ENTITY_COUNT) {
            throw new IllegalArgumentException("entity index out of range: " + index);
        }
        return String.format("ENT-%03d", index);
    }

    public static String formatSlotId(int index) {
        if (index < 0 || index >= SLOT_COUNT) {
            throw new IllegalArgumentException("slot index out of range: " + index);
        }
        return String.format("SLOT-%02d", index);
    }

    private static Tier tierFor(int index) {
        int third = ENTITY_COUNT / 3;
        if (index <= third) {
            return Tier.T3;
        }
        if (index <= third * 2) {
            return Tier.T2;
        }
        return Tier.T1;
    }
}
