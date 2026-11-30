package com.eneik.ontology.registry;

import java.util.List;
import java.util.Optional;

/**
 * Read model over the coded ontology registry.
 *
 * <p>All lookups are by code only; no real name is ever exposed.
 */
public interface OntologyRegistry {

    /** Total number of registered entities. */
    int size();

    /** Lookup by ENT code. */
    Optional<OntologyEntity> findByCode(String code);

    /** Members of a slot, ordered deterministically by code. */
    List<OntologyEntity> findBySlot(String slot);

    /** All registered entities, ordered deterministically by code. */
    List<OntologyEntity> all();
}
