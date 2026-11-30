package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Asserts the committed audit report shows 86 entities scanned with 0 matches.
 *
 * <p>Numbers are parsed explicitly to {@code long} before comparison so the
 * assertion never depends on a JSON-path-extracted numeric type.
 */
class CommittedAuditReportTest {

    private static final Path REPORT = Path.of("docs", "security", "entity-leak-guard.md");

    @Test
    void committedReportShows86EntitiesScannedAndZeroMatches() throws Exception {
        assertTrue(Files.exists(REPORT), "committed audit report must exist at " + REPORT);
        String content = Files.readString(REPORT, StandardCharsets.UTF_8);

        long scanned = extractNumber(content, "(\\d+)\\s+entities\\s+scanned");
        long matches = extractNumber(content, "(\\d+)\\s+matches");

        assertEquals(86L, scanned, "committed report must show 86 entities scanned");
        assertEquals(0L, matches, "committed report must show 0 matches");
    }

    private static long extractNumber(String content, String regex) {
        Matcher matcher = Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(content);
        assertTrue(matcher.find(), "report must contain a value matching /" + regex + "/");
        return Long.parseLong(matcher.group(1));
    }
}
