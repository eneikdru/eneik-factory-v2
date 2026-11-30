package com.eneik.ontology.registry;

import java.util.List;

/**
 * Ingests a catalogue document into the registry.
 *
 * <p>Idempotent by construction: each successful ingest builds a complete new
 * immutable snapshot and swaps it in one assignment, so running twice on the
 * same document yields an identical registry state and never duplicates
 * records. A failed ingest leaves the previous snapshot untouched.
 */
public final class OntologyIngestionService {

    private final OntologyCatalogueParser parser;
    private volatile OntologyRegistry current;

    public OntologyIngestionService() {
        this(new OntologyCatalogueParser());
    }

    public OntologyIngestionService(OntologyCatalogueParser parser) {
        this.parser = parser;
        this.current = new InMemoryOntologyRegistry(java.util.Collections.emptyList());
    }

    /**
     * Parses and validates the document, then atomically replaces the registry.
     *
     * @return the newly installed registry snapshot
     * @throws OntologyIngestionException if the document is invalid
     */
    public synchronized OntologyRegistry ingest(String json) {
        List<OntologyEntity> entities = parser.parse(json);
        OntologyRegistry next = new InMemoryOntologyRegistry(entities);
        this.current = next;
        return next;
    }

    /** Current registry snapshot. */
    public OntologyRegistry registry() {
        return current;
    }
}
