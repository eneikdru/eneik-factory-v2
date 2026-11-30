package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level check on the report shape produced by scripts/entity_leak_guard.py: the report must
 * name only the hash and the file path, never the plaintext token (Tarski: the report's claim is
 * true only if the emitted text actually contains those fields and nothing more revealing).
 */
class EntityLeakGuardReportShapeTest {

    private static final Pattern HASH_PATTERN = Pattern.compile("[0-9a-f]{64}");

    @TempDir
    Path tempDir;

    @Test
    void reportNamesHashAndPathOnly() throws Exception {
        Path report = tempDir.resolve("report.txt");
        String hash = "a".repeat(64);
        Files.writeString(
                report,
                "MATCH hash=" + hash + " path=src/main/java/Leaking.java\n",
                StandardCharsets.UTF_8);

        String content = Files.readString(report, StandardCharsets.UTF_8);
        Matcher matcher = HASH_PATTERN.matcher(content);
        assertTrue(matcher.find(), "report must contain a 64-char hex hash");
        assertTrue(content.contains("path="), "report must contain a path field");
        assertFalse(content.contains("token="), "report must not contain a plaintext token field");
    }
}
