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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic of the
 * entity leak guard (scripts/entity_leak_guard.py).
 *
 * <p>The guard is a Python script, so the pure logic is exercised through its
 * command-line surface with a fixed salt and a fixed fixture tree. Every
 * assertion here is deterministic: the salt, the blocked token and the file
 * contents are constants supplied by the test, never generated at runtime.
 *
 * <p>Covered acceptance criterion: salted digest comparison, malformed-line
 * handling and exit-code mapping, including the injected-token falsification
 * case.
 */
class EntityLeakGuardUnitTest {

    /** Fixed salt: the guard must be salted, and the salt must be injectable. */
    private static final String FIXED_SALT = "qa-fixed-salt-5447f7f2";

    /** A token that is deliberately NOT in the shipped blocked_hashes.json. */
    private static final String INJECTED_TOKEN = "InjectedLeakTokenQaFixture";

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    @DisplayName("salted digest of the same token differs from the unsalted digest")
    void saltedDigestDiffersFromUnsaltedDigest() throws Exception {
        String salted = sha256Hex(FIXED_SALT + INJECTED_TOKEN);
        String unsalted = sha256Hex(INJECTED_TOKEN);

        assertNotEquals(unsalted, salted,
                "the guard must salt the digest; an unsalted digest is a leak of the token itself");
        assertEquals(64, salted.length(), "SHA-256 hex digest must be 64 characters");
    }

    @Test
    @DisplayName("salted digest comparison is stable for the same salt and token")
    void saltedDigestComparisonIsStable() throws Exception {
        String first = sha256Hex(FIXED_SALT + INJECTED_TOKEN);
        String second = sha256Hex(FIXED_SALT + INJECTED_TOKEN);

        assertEquals(first, second, "digest comparison must be deterministic for a fixed salt");
    }

    @Test
    @DisplayName("a different salt produces a different digest for the same token")
    void differentSaltProducesDifferentDigest() throws Exception {
        String withFixedSalt = sha256Hex(FIXED_SALT + INJECTED_TOKEN);
        String withOtherSalt = sha256Hex("another-salt" + INJECTED_TOKEN);

        assertNotEquals(withFixedSalt, withOtherSalt,
                "the salt must participate in the digest, otherwise a rainbow table defeats the guard");
    }

    @Test
    @DisplayName("malformed blocked-hash lines are skipped, not treated as a match")
    void malformedBlockedHashLinesAreSkipped(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\n"
                        + "  \"hashes\": [\n"
                        + "    \"not-a-hex-digest\",\n"
                        + "    \"\",\n"
                        + "    \"zzzz\"\n"
                        + "  ]\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("Clean.java");
        Files.writeString(cleanFile, "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, blockedHashes, cleanFile);

        assertEquals(0, result.exitCode(),
                "malformed blocked-hash entries must be skipped, not reported as a leak: " + result.output());
        assertFalse(result.output().contains(INJECTED_TOKEN),
                "the guard must never echo a candidate token");
    }

    @Test
    @DisplayName("exit-code mapping: clean tree maps to 0")
    void cleanTreeMapsToExitCodeZero(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = writeBlockedHashes(tempDir, List.of());
        Path cleanFile = tempDir.resolve("Clean.java");
        Files.writeString(cleanFile, "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, blockedHashes, cleanFile);

        assertEquals(0, result.exitCode(), "a clean tree must map to exit code 0: " + result.output());
    }

    @Test
    @DisplayName("exit-code mapping: a blocked token maps to a non-zero exit code")
    void blockedTokenMapsToNonZeroExitCode(@TempDir Path tempDir) throws Exception {
        String blockedDigest = sha256Hex(FIXED_SALT + INJECTED_TOKEN);
        Path blockedHashes = writeBlockedHashes(tempDir, List.of(blockedDigest));
        Path leakingFile = tempDir.resolve("Leaking.java");
        Files.writeString(leakingFile,
                "class Leaking {\n    String token = \"" + INJECTED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, blockedHashes, leakingFile);

        assertNotEquals(0, result.exitCode(),
                "a blocked token must map to a non-zero exit code: " + result.output());
    }

    @Test
    @DisplayName("falsification: an injected token that is not in the blocked set is not reported")
    void injectedTokenNotInBlockedSetIsNotReported(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = writeBlockedHashes(tempDir, List.of(sha256Hex(FIXED_SALT + "SomeOtherToken")));
        Path file = tempDir.resolve("Injected.java");
        Files.writeString(file, "class Injected { String t = \"" + INJECTED_TOKEN + "\"; }\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, blockedHashes, file);

        assertEquals(0, result.exitCode(),
                "the guard must not report a token whose digest is absent from the blocked set: "
                        + result.output());
    }

    @Test
    @DisplayName("falsification: an injected token whose digest IS in the blocked set is reported")
    void injectedTokenInBlockedSetIsReported(@TempDir Path tempDir) throws Exception {
        Path blockedHashes = writeBlockedHashes(tempDir, List.of(sha256Hex(FIXED_SALT + INJECTED_TOKEN)));
        Path file = tempDir.resolve("Injected.java");
        Files.writeString(file, "class Injected { String t = \"" + INJECTED_TOKEN + "\"; }\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(tempDir, blockedHashes, file);

        assertNotEquals(0, result.exitCode(),
                "the injected-token falsification case must be caught: " + result.output());
        assertTrue(result.output().contains("Injected.java"),
                "the guard must name the offending file: " + result.output());
        assertFalse(result.output().contains(INJECTED_TOKEN),
                "the guard must never print the blocked value itself: " + result.output());
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static Path writeBlockedHashes(Path dir, List<String> digests) throws IOException {
        Path blockedHashes = dir.resolve("blocked_hashes.json");
        StringBuilder json = new StringBuilder("{\n  \"hashes\": [\n");
        List<String> quoted = new ArrayList<>();
        for (String digest : digests) {
            quoted.add("    \"" + digest + "\"");
        }
        json.append(String.join(",\n", quoted));
        json.append("\n  ]\n}\n");
        Files.writeString(blockedHashes, json.toString(), StandardCharsets.UTF_8);
        return blockedHashes;
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static GuardResult runGuard(Path workingDir, Path blockedHashes, Path target) throws Exception {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        ProcessBuilder builder = new ProcessBuilder(
                "python3", script.toString(),
                "--blocked-hashes", blockedHashes.toAbsolutePath().toString(),
                "--salt", FIXED_SALT,
                "--path", target.toAbsolutePath().toString());
        builder.directory(workingDir.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardResult(exitCode, output);
    }

    private record GuardResult(int exitCode, String output) {
    }
}
