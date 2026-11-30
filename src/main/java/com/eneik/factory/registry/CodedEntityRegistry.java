package com.eneik.factory.registry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Immutable registry of coded entities keyed only by rigid coded identifiers
 * (ENT-001..ENT-086).
 *
 * <p>Invariants:
 * <ul>
 *   <li>Every key is a coded id matching {@code ENT-\d{3}}; no real or personal
 *       name is ever stored or exposed.</li>
 *   <li>The registry is immutable after construction, so concurrent readers
 *       always observe identical results for the same id.</li>
 *   <li>Lookups of unknown ids return an explicit not-found result instead of
 *       throwing or returning {@code null}.</li>
 * </ul>
 */
public final class CodedEntityRegistry {

    private static final Pattern CODED_ID = Pattern.compile("ENT-\\d{3}");

    private final Map<String, CodedEntity> entities;

    private CodedEntityRegistry(Map<String, CodedEntity> entities) {
        this.entities = Collections.unmodifiableMap(new LinkedHashMap<>(entities));
    }

    /**
     * Builds a registry from the supplied entities, rejecting duplicate ids and
     * malformed coded identifiers.
     */
    public static CodedEntityRegistry of(Iterable<CodedEntity> source) {
        Objects.requireNonNull(source, "source");
        Map<String, CodedEntity> byId = new LinkedHashMap<>();
        for (CodedEntity entity : source) {
            Objects.requireNonNull(entity, "entity");
            String id = entity.codedId();
            if (id == null || !CODED_ID.matcher(id).matches()) {
                throw new IllegalArgumentException("Malformed coded id: " + id);
            }
            if (byId.putIfAbsent(id, entity) != null) {
                throw new IllegalArgumentException("Duplicate coded id: " + id);
            }
        }
        return new CodedEntityRegistry(byId);
    }

    /**
     * Resolves a coded id to its entity, slot, tier and weights.
     *
     * @return a present resolution when the id is known, otherwise an explicit
     *         not-found resolution (never {@code null}, never an exception).
     */
    public EntityResolution resolve(String codedId) {
        if (codedId == null) {
            return EntityResolution.notFound(null);
        }
        CodedEntity entity = entities.get(codedId);
        if (entity == null) {
            return EntityResolution.notFound(codedId);
        }
        return EntityResolution.found(entity);
    }

    /** @return the immutable set of all resolvable coded ids. */
    public Set<String> codedIds() {
        return Collections.unmodifiableSet(new TreeSet<>(entities.keySet()));
    }

    /** @return the number of registered entities. */
    public int size() {
        return entities.size();
    }

    /** @return the entity for a coded id, if present. */
    public Optional<CodedEntity> find(String codedId) {
        if (codedId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(entities.get(codedId));
    }
}
