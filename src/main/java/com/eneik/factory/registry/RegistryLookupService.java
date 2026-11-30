package com.eneik.factory.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Read-only registry lookup service. Resolves coded entity ids to their owning
 * slot and coded metadata, and resolves slots to their member codes.
 *
 * <p>The coded id (ENT-001..ENT-086) and slot id (SLOT-00..SLOT-12) are the
 * only identifiers this service exposes. No real-name field exists on any
 * returned view by construction, so consumers cannot reconstruct a real name
 * from a lookup result.</p>
 *
 * <p>Malformed or unknown codes never throw and never leak stack traces or
 * file content: they yield a coded error identifier instead.</p>
 */
public final class RegistryLookupService {

    /** Coded error identifier for a syntactically invalid code. */
    public static final String ERROR_INVALID_CODE = "REGISTRY_INVALID_CODE";

    /** Coded error identifier for a well-formed but unknown code. */
    public static final String ERROR_ENTITY_NOT_FOUND = "REGISTRY_ENTITY_NOT_FOUND";

    /** Coded error identifier for a well-formed but unknown slot. */
    public static final String ERROR_SLOT_NOT_FOUND = "REGISTRY_SLOT_NOT_FOUND";

    private static final Pattern ENTITY_CODE = Pattern.compile("ENT-\\d{3}");
    private static final Pattern SLOT_CODE = Pattern.compile("SLOT-\\d{2}");

    private final CodedEntityRegistry registry;

    public RegistryLookupService(CodedEntityRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /** Builds a service over the canonical registry. */
    public static RegistryLookupService canonical() {
        return new RegistryLookupService(CodedEntityRegistry.canonical());
    }

    /**
     * Resolves a coded entity id to its owning slot and coded metadata.
     *
     * @param code the coded entity id, e.g. {@code ENT-042}
     * @return a found lookup carrying the coded view, or a coded error
     */
    public RegistryLookupResult resolveEntity(String code) {
        if (code == null || !ENTITY_CODE.matcher(code).matches()) {
            return RegistryLookupResult.error(ERROR_INVALID_CODE);
        }
        EntityResolution resolution = registry.resolve(code);
        Optional<CodedEntity> entity = resolution.entity();
        if (entity.isEmpty()) {
            return RegistryLookupResult.error(ERROR_ENTITY_NOT_FOUND);
        }
        return RegistryLookupResult.found(CodedEntityView.from(entity.get()));
    }

    /**
     * Resolves a slot id to all of its member codes in stable ascending order.
     *
     * @param slotId the slot id, e.g. {@code SLOT-05}
     * @return a found lookup carrying the slot view, or a coded error
     */
    public RegistryLookupResult resolveSlot(String slotId) {
        if (slotId == null || !SLOT_CODE.matcher(slotId).matches()) {
            return RegistryLookupResult.error(ERROR_INVALID_CODE);
        }
        Set<String> members = new TreeSet<>();
        for (String entityId : registry.entityIds()) {
            CodedEntity entity = registry.resolve(entityId).entity().orElseThrow();
            if (entity.slotId().equals(slotId)) {
                members.add(entity.entityId());
            }
        }
        if (members.isEmpty()) {
            return RegistryLookupResult.error(ERROR_SLOT_NOT_FOUND);
        }
        return RegistryLookupResult.found(SlotView.of(slotId, members));
    }

    /**
     * Immutable coded view of a single entity. Carries only coded identifiers
     * and weights; there is no real-name field.
     */
    public static final class CodedEntityView {

        private final String code;
        private final String slot;
        private final String tier;
        private final double baseWeight;
        private final double maxWeight;

        private CodedEntityView(String code, String slot, String tier, double baseWeight, double maxWeight) {
            this.code = code;
            this.slot = slot;
            this.tier = tier;
            this.baseWeight = baseWeight;
            this.maxWeight = maxWeight;
        }

        static CodedEntityView from(CodedEntity entity) {
            return new CodedEntityView(
                    entity.entityId(),
                    entity.slotId(),
                    entity.tier().name(),
                    entity.baseWeight(),
                    entity.weightCeiling());
        }

        public String code() {
            return code;
        }

        public String slot() {
            return slot;
        }

        public String tier() {
            return tier;
        }

        public double baseWeight() {
            return baseWeight;
        }

        public double maxWeight() {
            return maxWeight;
        }
    }

    /**
     * Immutable coded view of a slot: its id and its member codes in stable
     * ascending order. No derived field reconstructs a real name.
     */
    public static final class SlotView {

        private final String slot;
        private final List<String> memberCodes;

        private SlotView(String slot, List<String> memberCodes) {
            this.slot = slot;
            this.memberCodes = Collections.unmodifiableList(new ArrayList<>(memberCodes));
        }

        static SlotView of(String slot, Set<String> members) {
            return new SlotView(slot, new ArrayList<>(members));
        }

        public String slot() {
            return slot;
        }

        public List<String> memberCodes() {
            return memberCodes;
        }
    }
}
