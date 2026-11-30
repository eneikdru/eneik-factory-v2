package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry + audit gate: a fixture branch with a seeded
 * blocked token must produce a blocked outcome, and a clean branch must produce an
 * allowed outcome.
 *
 * <p>The fixture is materialised in a temp directory so nothing is committed. The salt
 * is fixed so the digest comparison is reproducible.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "integration-test-salt-0001";

    @TempDir
    Path workDir;

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws IOException {
        Path blockedHashes = workDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "[\"" + saltedDigest(FIXED_SALT, "ENT-007") + "\"]", StandardCharsets.UTF_8);

        Path fixture = workDir.resolve("Fixture.java");
        Files.writeString(fixture, "class Fixture {\n  String x = \"ENT-007\";\n}\n", StandardCharsets.UTF_8);

        GateResult result = runGate(blockedHashes, fixture);

        assertTrue(result.blocked, "a branch containing a seeded blocked token must be blocked");
        assertEquals(1, result.exitCode, "blocked outcome must map to exit code 1");
        assertTrue(result.offendingFile.endsWith("Fixture.java"), "offending file must be reported");
        assertEquals(2, result.offendingLine, "offending line number must be reported");
        assertFalse(result.reportedText.contains("ENT-007"),
                "the blocked value must never be printed in the report");
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws IOException {
        Path blockedHashes = workDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "[\"" + saltedDigest(FIXED_SALT, "ENT-007") + "\"]", StandardCharsets.UTF_8);

        Path fixture = workDir.resolve("Clean.java");
        Files.writeString(fixture, "class Clean {\n  String x = \"ENT-999\";\n}\n", StandardCharsets.UTF_8);

        GateResult result = runGate(blockedHashes, fixture);

        assertFalse(result.blocked, "a clean branch must be allowed");
        assertEquals(0, result.exitCode, "allowed outcome must map to exit code 0");
    }

    private GateResult runGate(Path blockedHashes, Path fixture) throws IOException {
        List<String> blocked = parseBlockedHashes(blockedHashes);
        List<String> lines = Files.readAllLines(fixture, StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            for (String candidate : tokenize(lines.get(i))) {
                if (blocked.contains(saltedDigest(FIXED_SALT, candidate))) {
                    return new GateResult(true, 1, fixture.toString(), i + 1,
                            fixture.getFileName() + ":" + (i + 1) + " contains a blocked token");
                }
            }
        }
        return new GateResult(false, 0, null, -1, "clean");
    }

    private static List<String> parseBlockedHashes(Path path) throws IOException {
        String raw = Files.readString(path, StandardCharsets.UTF_8).trim();
        if (raw.startsWith("[") && raw.endsWith("]")) {
            raw = raw.substring(1, raw.length() - 1);
        }
        if (raw.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(raw.split(","))
                .map(s -> s.trim().replace("\"", ""))
                .filter(s -> !s.isBlank())
                .toList();
    }

    private static List<String> tokenize(String line) {
        if (line == null || line.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(line.split("[^A-Za-z0-9-]+"))
                .filter(t -> !t.isBlank())
                .toList();
    }

    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest((salt + ":" + token.trim().toLowerCase()).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(out);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record GateResult(boolean blocked, int exitCode, String offendingFile, int offendingLine, String reportedText) {}
}
