package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit wiring around the
 * entity leak guard.
 *
 * <p>Each test builds a real fixture branch (a real directory tree with real
 * files) and runs the real guard script against it. No mocks: the outcome
 * asserted is the outcome the guard actually produced.
 *
 * <p>Covered acceptance criterion: a fixture branch with a seeded blocked
 * token produces a blocked PR outcome and a clean branch produces an allowed
 * one.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "qa-fixed-salt-5447f7f2";
    private static final String SEEDED_TOKEN = "SeededBlockedTokenQaFixture";
    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    @DisplayName("clean fixture branch produces an allowed outcome")
    void cleanBranchProducesAllowedOutcome(@TempDir Path branch) throws Exception {
        seedBranch(branch, false);
        Path blockedHashes = writeBlockedHashes(branch, List.of(sha256Hex(FIXED_SALT + SEEDED_TOKEN)));

        GuardResult result = runGuard(branch, blockedHashes);

        assertEquals(0, result.exitCode(),
                "a clean branch must be allowed: " + result.output());
        assertFalse(result.output().contains(SEEDED_TOKEN),
                "the guard must never print the blocked value: " + result.output());
    }

    @Test
    @DisplayName("fixture branch with a seeded blocked token produces a blocked outcome")
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path branch) throws Exception {
        seedBranch(branch, true);
        Path blockedHashes = writeBlockedHashes(branch, List.of(sha256Hex(FIXED_SALT + SEEDED_TOKEN)));

        GuardResult result = runGuard(branch, blockedHashes);

        assertNotEquals(0, result.exitCode(),
                "a branch containing a seeded blocked token must be blocked: " + result.output());
        assertTrue(result.output().contains("Seeded.java"),
                "the blocked outcome must name the offending file: " + result.output());
        assertFalse(result.output().contains(SEEDED_TOKEN),
                "the blocked outcome must not print the blocked value: " + result.output());
    }

    @Test
    @DisplayName("the registry fixture is itself free of blocked tokens")
    void registryFixtureIsFreeOfBlockedTokens(@TempDir Path branch) throws Exception {
        seedBranch(branch, false);
        Path blockedHashes = writeBlockedHashes(branch, List.of(sha256Hex(FIXED_SALT + SEEDED_TOKEN)));

        GuardResult result = runGuard(branch, blockedHashes);

        assertEquals(0, result.exitCode(),
                "the registry fixture must not itself contain a blocked token: " + result.output());
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static void seedBranch(Path branch, boolean withLeak) throws IOException {
        Path registryDir = branch.resolve("src/main/resources/registry");
        Files.createDirectories(registryDir);
        Files.writeString(registryDir.resolve("entities.json"),
                "{\n  \"entities\": [\n    { \"id\": \"ENT-001\", \"slot\": \"SLOT-00\" }\n  ]\n}\n",
                StandardCharsets.UTF_8);

        Path sourceDir = branch.resolve("src/main/java/com/eneik/factory/registry");
        Files.createDirectories(sourceDir);
        Files.writeString(sourceDir.resolve("CodedEntity.java"),
                "package com.eneik.factory.registry;\n\npublic record CodedEntity(String id, String slot) {}\n",
                StandardCharsets.UTF_8);

        if (withLeak) {
            Files.writeString(sourceDir.resolve("Seeded.java"),
                    "package com.eneik.factory.registry;\n\nclass Seeded {\n    String token = \""
                            + SEEDED_TOKEN + "\";\n}\n",
                    StandardCharsets.UTF_8);
        }
    }

    private static Path writeBlockedHashes(Path dir, List<String> digests) throws IOException {
        Path blockedHashes = dir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\n  \"hashes\": [\n");
        json.append(String.join(",\n", digests.stream().map(d -> "    \"" + d + "\"").toList()));
        json.append("\n  ]\n}\n");
        Files.writeString(blockedHashes, json.toString(), StandardCharsets.UTF_8);
        return blockedHashes;
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static GuardResult runGuard(Path branch, Path blockedHashes) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", blockedHashes.toAbsolutePath().toString(),
                "--salt", FIXED_SALT,
                "--path", branch.toAbsolutePath().toString());
        builder.directory(branch.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardResult(exitCode, output);
    }

    private record GuardResult(int exitCode, String output) {
    }
}
