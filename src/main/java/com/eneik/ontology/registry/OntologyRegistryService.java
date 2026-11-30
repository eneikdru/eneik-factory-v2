package com.eneik.ontology.registry;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

/**
 * Loads the ontology catalogue once and serves code-only lookups.
 *
 * <p>Idempotency: {@link #reload()} replaces the whole registry atomically from
 * the same resource, so running ingestion twice yields identical state and no
 * duplicate records. The registry is swapped by a single volatile write, never
 * mutated in place.
 */
public final class OntologyRegistryService {

    private static final String DEFAULT_RESOURCE = "/ontology/ONTOLOGY_ENTITIES.json";

    private final String resourcePath;
    private final OntologyCatalogueParser parser;
    private volatile OntologyRegistry registry;

    public OntologyRegistryService() {
        this(DEFAULT_RESOURCE, new OntologyCatalogueParser());
    }

    public OntologyRegistryService(String resourcePath, OntologyCatalogueParser parser) {
        this.resourcePath = resourcePath;
        this.parser = parser;
        this.registry = load();
    }

    public OntologyRegistry registry() {
        return registry;
    }

    public List<OntologyEntity> bySlot(String slot) {
        return registry.bySlot(slot);
    }

    public OntologyEntity byCode(String code) {
        return registry.byCode(code);
    }

    /** Re-ingests the catalogue. Idempotent: same file, same resulting state. */
    public synchronized OntologyRegistry reload() {
        OntologyRegistry reloaded = load();
        this.registry = reloaded;
        return reloaded;
    }

    private OntologyRegistry load() {
        try (InputStream input = OntologyRegistryService.class.getResourceAsStream(resourcePath)) {
            if (input == null) {
                throw new OntologyIngestionException("MISSING_CATALOGUE", "resource=" + resourcePath, "catalogue resource not found");
            }
            return parser.parse(input);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
