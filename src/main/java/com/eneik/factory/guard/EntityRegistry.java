package com.eneik.factory.guard;

import java.util.List;
import java.util.Objects;

/**
 * Read-only view of the anonymised entity registry.
 *
 * <p>The registry stores only salted digests keyed by opaque entity ids
 * (ENT-001..ENT-086). No real name is ever persisted or returned.
 */
public interface EntityRegistry {

    /** Returns the salted digests of all blocked entities. */
    List<String> blockedDigests();

    /** Returns the salt used to compute digests. */
    String salt();

    /**
     * In-memory registry used by tests and by the local verification runner.
     * Deterministic: no clock, no randomness.
     */
    final class InMemory implements EntityRegistry {
        private final String salt;
        private final List<String> digests;

        public InMemory(String salt, List<String> digests) {
            this.salt = Objects.requireNonNull(salt, "salt");
            this.digests = List.copyOf(Objects.requireNonNull(digests, "digests"));
        }

        @Override
        public List<String> blockedDigests() {
            return digests;
        }

        @Override
        public String salt() {
            return salt;
        }
    }
}
