package com.eneik.factory.registry;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Loads a {@link CodedEntityRegistry} from a catalogue and enforces the
 * closed-world invariant that the resolvable ids are exactly ENT-001..ENT-086.
 */
public final class CodedEntityRegistryLoader {

    public static final int EXPECTED_ENTITY_COUNT = 86;

    private CodedEntityRegistryLoader() {
    }

    /**
     * Builds a registry from the supplied entities and verifies that the set of
     * coded ids equals ENT-001..ENT-086 exactly.
     *
     * @throws IllegalStateException when the catalogue does not cover the exact
     *         expected set of coded ids.
     */
    public static CodedEntityRegistry load(Iterable<CodedEntity> source) {
        Objects.requireNonNull(source, "source");
        List<CodedEntity> entities = new ArrayList<>();
        for (CodedEntity entity : source) {
            entities.add(entity);
        }
        CodedEntityRegistry registry = CodedEntityRegistry.of(entities);
        verifyExactCoverage(registry.codedIds());
        return registry;
    }

    /** @return the canonical expected set ENT-001..ENT-086. */
    public static Set<String> expectedCodedIds() {
        Set<String> ids = new TreeSet<>();
        for (int i = 1; i <= EXPECTED_ENTITY_COUNT; i++) {
            ids.add(String.format("ENT-%03d", i));
        }
        return ids;
    }

    private static void verifyExactCoverage(Set<String> actual) {
        Set<String> expected = expectedCodedIds();
        if (!expected.equals(actual)) {
            Set<String> missing = new TreeSet<>(expected);
            missing.removeAll(actual);
            Set<String> unexpected = new TreeSet<>(actual);
            unexpected.removeAll(expected);
            throw new IllegalStateException(
                    "Registry coverage mismatch: missing=" + missing + ", unexpected=" + unexpected);
        }
    }
}
