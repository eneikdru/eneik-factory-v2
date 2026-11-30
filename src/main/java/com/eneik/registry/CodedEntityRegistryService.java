package com.eneik.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Resolves coded entity identifiers (ENT-001..ENT-086) to their slot, tier and
 * weights.
 *
 * <p>Rigid designation: the registry is keyed exclusively by coded identifiers.
 * There is deliberately no accessor for a personal or real name anywhere in
 * this type or in {@link CodedEntityResolution} - the coded id is the only
 * referent, so downstream weighting and ranking code has no path to a real
 * name.</p>
 *
 * <p>Immutability: the backing map is copied into an unmodifiable snapshot at
 * construction time and never mutated afterwards. Concurrent readers therefore
 * always observe identical results for the same coded id.</p>
 */
public final class CodedEntityRegistryService {

    private final Map<String, CodedEntityResolution> byCodedId;

    private CodedEntityRegistryService(Map<String, CodedEntityResolution> byCodedId) {
        this.byCodedId = Collections.unmodifiableMap(new LinkedHashMap<>(byCodedId));
    }

    /**
     * Builds a registry from the supplied resolutions. Duplicate coded ids are
     * rejected: one identifier must have exactly one meaning across the whole
     * system.
     */
    public static CodedEntityRegistryService of(Iterable<CodedEntityResolution> resolutions) {
        Objects.requireNonNull(resolutions, "resolutions");
        Map<String, CodedEntityResolution> map = new LinkedHashMap<>();
        for (CodedEntityResolution resolution : resolutions) {
            Objects.requireNonNull(resolution, "resolution");
            String codedId = resolution.codedId();
            if (map.putIfAbsent(codedId, resolution) != null) {
                throw new IllegalArgumentException("Duplicate coded id: " + codedId);
            }
        }
        return new CodedEntityRegistryService(map);
    }

    /**
     * Resolves a coded id. Unknown ids (including {@code null}) yield
     * {@link Optional#empty()} - never an exception and never a null
     * dereference.
     */
    public Optional<CodedEntityResolution> resolve(String codedId) {
        if (codedId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byCodedId.get(codedId));
    }

    /**
     * Returns the set of all resolvable coded ids, in ascending coded order.
     */
    public Set<String> codedIds() {
        return Collections.unmodifiableSet(new TreeMap<>(byCodedId).keySet());
    }

    public int size() {
        return byCodedId.size();
    }
}
