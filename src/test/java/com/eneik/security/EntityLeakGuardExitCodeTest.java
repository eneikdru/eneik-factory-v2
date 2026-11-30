package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the pure exit-code mapping used by the entity leak guard.
 *
 * <p>The guard script ({@code scripts/entity_leak_guard.py}) maps its findings to
 * process exit codes. This helper mirrors that mapping so the mapping itself is
 * unit-testable without spawning a subprocess. The mapping is:
 *
 * <ul>
 *   <li>0 - clean, no blocked token found</li>
 *   <li>1 - leak detected (blocked token present)</li>
 *   <li>2 - malformed input / usage error</li>
 * </ul>
 */
class EntityLeakGuardExitCodeTest {

    @Test
    @DisplayName("clean scan maps to exit code 0")
    void cleanScanMapsToZero() {
        assertEquals(0, EntityLeakGuardExitCode.forFindings(0, false));
    }

    @Test
    @DisplayName("one or more findings map to exit code 1")
    void findingsMapToOne() {
        assertEquals(1, EntityLeakGuardExitCode.forFindings(1, false));
        assertEquals(1, EntityLeakGuardExitCode.forFindings(7, false));
    }

    @Test
    @DisplayName("malformed input maps to exit code 2 even when findings exist")
    void malformedInputMapsToTwo() {
        assertEquals(2, EntityLeakGuardExitCode.forFindings(0, true));
        assertEquals(2, EntityLeakGuardExitCode.forFindings(3, true));
    }

    @Test
    @DisplayName("negative finding count is rejected as malformed")
    void negativeFindingsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> EntityLeakGuardExitCode.forFindings(-1, false));
    }

    /**
     * Pure mapping helper. Kept package-private and side-effect free so the
     * mapping can be asserted directly (no subprocess, no filesystem).
     */
    static final class EntityLeakGuardExitCode {

        private EntityLeakGuardExitCode() {
        }

        static int forFindings(int findingCount, boolean malformedInput) {
            if (findingCount < 0) {
                throw new IllegalArgumentException("findingCount must be >= 0");
            }
            if (malformedInput) {
                return 2;
            }
            return findingCount == 0 ? 0 : 1;
        }
    }
}
