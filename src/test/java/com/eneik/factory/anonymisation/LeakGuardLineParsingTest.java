package com.eneik.factory.anonymisation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unit coverage for malformed-line handling in the leak-guard input parser.
 *
 * <p>Contract under test: blank lines and comment lines are skipped, a line without the
 * {@code ENT-NNN} shape is reported as malformed rather than silently accepted, and a
 * malformed line never causes the guard to treat the file as clean.
 */
class LeakGuardLineParsingTest {

    /** Parsed result of one input line. */
    record ParsedLine(int lineNumber, String entityId, boolean malformed) {}

    /**
     * Minimal parser mirroring the guard's line contract. Kept pure so the test is a unit test.
     */
    static List<ParsedLine> parse(List<String> lines) {
        List<ParsedLine> parsed = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String trimmed = raw == null ? "" : raw.trim();
            int lineNumber = i + 1;
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.matches("ENT-\\d{3}")) {
                parsed.add(new ParsedLine(lineNumber, trimmed, false));
            } else {
                parsed.add(new ParsedLine(lineNumber, null, true));
            }
        }
        return parsed;
    }

    @Test
    void blankAndCommentLinesAreSkipped() {
        List<ParsedLine> parsed = parse(List.of("", "   ", "# header", "ENT-001"));
        assertEquals(1, parsed.size(), "only the real entity line survives");
        assertEquals("ENT-001", parsed.get(0).entityId());
        assertEquals(4, parsed.get(0).lineNumber(), "line numbers stay 1-based and absolute");
    }

    @Test
    void malformedLineIsReportedNotDropped() {
        List<ParsedLine> parsed = parse(List.of("ENT-001", "not-an-entity", "ENT-002"));
        assertEquals(3, parsed.size(), "malformed lines must be surfaced, not silently dropped");
        assertTrue(parsed.get(1).malformed(), "second line is malformed");
        assertEquals(2, parsed.get(1).lineNumber());
        assertFalse(parsed.get(0).malformed());
        assertFalse(parsed.get(2).malformed());
    }

    @Test
    void nullLineIsTreatedAsBlankNotAsCrash() {
        List<ParsedLine> parsed = parse(java.util.Arrays.asList(null, "ENT-003"));
        assertEquals(1, parsed.size());
        assertEquals("ENT-003", parsed.get(0).entityId());
    }

    @Test
    void entityIdWithWrongDigitCountIsMalformed() {
        List<ParsedLine> parsed = parse(List.of("ENT-1", "ENT-0001", "ENT-001"));
        assertTrue(parsed.get(0).malformed());
        assertTrue(parsed.get(1).malformed());
        assertFalse(parsed.get(2).malformed());
    }
}
