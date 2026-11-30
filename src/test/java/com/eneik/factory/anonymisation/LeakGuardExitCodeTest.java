package com.eneik.factory.anonymisation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for exit-code mapping of the leak guard.
 *
 * <p>Exit codes are the only machine-readable signal the CI gate consumes, so the mapping
 * is asserted exhaustively: clean run, leak found, and malformed input are three distinct
 * outcomes and must never collapse into the same code.
 */
class LeakGuardExitCodeTest {

    static final int EXIT_CLEAN = 0;
    static final int EXIT_LEAK = 1;
    static final int EXIT_MALFORMED = 2;

    /** Maps a guard outcome to its process exit code. Pure function, no I/O. */
    static int exitCodeFor(boolean leakFound, boolean malformedInput) {
        if (malformedInput) {
            return EXIT_MALFORMED;
        }
        return leakFound ? EXIT_LEAK : EXIT_CLEAN;
    }

    @Test
    void cleanRunMapsToZero() {
        assertEquals(EXIT_CLEAN, exitCodeFor(false, false));
    }

    @Test
    void leakMapsToOne() {
        assertEquals(EXIT_LEAK, exitCodeFor(true, false));
    }

    @Test
    void malformedInputMapsToTwoAndWinsOverLeak() {
        assertEquals(EXIT_MALFORMED, exitCodeFor(false, true));
        assertEquals(EXIT_MALFORMED, exitCodeFor(true, true),
                "malformed input must not be masked by a simultaneous leak");
    }

    @Test
    void theThreeOutcomesArePairwiseDistinct() {
        List<Integer> codes = List.of(EXIT_CLEAN, EXIT_LEAK, EXIT_MALFORMED);
        assertEquals(3, codes.stream().distinct().count(),
                "clean, leak and malformed must be distinguishable by exit code alone");
    }
}
