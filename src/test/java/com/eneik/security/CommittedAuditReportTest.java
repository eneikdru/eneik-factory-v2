package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Verifies the committed audit report records a clean end-to-end run of the
 * leak guard over the repository: 86 entities scanned, 0 matches.
 *
 * <p>The report is a committed artefact under {@code docs/security/}; the test
 * reads it from the classpath so it fails if the report is missing or stale.
 */
class CommittedAuditReportTest {

    private static final String REPORT_RESOURCE = "security/entity-leak-guard-report.json";

    private String report() throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(REPORT_RESOURCE)) {
            assertNotNull(in, "committed audit report must be on the test classpath: " + REPORT_RESOURCE);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void reportRecordsEightySixEntitiesScanned() throws IOException {
        String json = report();
        assertTrue(json.contains("\"entities_scanned\": 86"),
                "committed report must record 86 entities scanned, got: " + json);
    }

    @Test
    void reportRecordsZeroMatches() throws IOException {
        String json = report();
        assertTrue(json.contains("\"matches\": 0"),
                "committed report must record 0 matches, got: " + json);
        assertTrue(json.contains("\"leaked\": false"),
                "committed report must record a clean result, got: " + json);
    }

    @Test
    void reportContainsNoPlaintextNames() throws IOException {
        String json = report();
        assertEquals(-1, json.indexOf("plaintext"),
                "committed report must not carry a plaintext field");
    }
}
