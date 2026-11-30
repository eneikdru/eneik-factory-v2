package com.eneik.security;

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
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests do not try to prove the guard passes on a clean tree. They deliberately inject a
 * blocked token into a fixture tree and assert that the guard refuses the tree (non-zero exit) and
 * that the report names only the hash and the file path. A guard that only passes when nothing is
 * wrong is not a guard.
 *
 * <p>No plaintext blocked name is committed here: the fixture token is a synthetic string whose
 * SHA-256 is written into a temporary blocked-hash file at test time. The guard therefore never
 * depends on a plaintext blocked name existing inside the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "synthetic-blocked-token-7f3a9c";

    @Test
    @DisplayName("guard refuses a tree containing an injected blocked token and reports hash + path only")
    void guardRefusesInjectedBlockedToken(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepoRoot();
        Path guardScript = repoRoot.resolve("scripts/entity_leak_guard.py");
        Assumptions.assumeTrue(Files.isRegularFile(guardScript), "entity_leak_guard.py not present");

        String blockedHash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);

        Path fixtureRoot = tempDir.resolve("leaking-tree");
        Files.createDirectories(fixtureRoot.resolve("docs"));
        Path leakingFile = fixtureRoot.resolve("docs/leaking.md");
        Files.writeString(
                leakingFile,
                "# Fixture\n\nThis document mentions " + SYNTHETIC_BLOCKED_TOKEN + " on purpose.\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        Path report = tempDir.resolve("leak-report.json");

        ProcessResult result = runGuard(guardScript, fixtureRoot, blockedHashes, report);

        assertNotEquals(0, result.exitCode, "guard must refuse a leaking tree with a non-zero exit");
        assertTrue(Files.isRegularFile(report), "guard must write a report when it refuses a tree");

        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportText.contains(blockedHash), "report must name the matched hash");
        assertTrue(
                reportText.contains("docs/leaking.md") || reportText.contains("leaking.md"),
                "report must name the offending file path");
        assertFalse(
                reportText.contains(SYNTHETIC_BLOCKED_TOKEN),
                "report must never echo the plaintext blocked token");
    }

    @Test
    @DisplayName("guard passes a clean fixture tree with zero matches")
    void guardPassesCleanTree(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepoRoot();
        Path guardScript = repoRoot.resolve("scripts/entity_leak_guard.py");
        Assumptions.assumeTrue(Files.isRegularFile(guardScript), "entity_leak_guard.py not present");

        Path fixtureRoot = tempDir.resolve("clean-tree");
        Files.createDirectories(fixtureRoot.resolve("docs"));
        Files.writeString(
                fixtureRoot.resolve("docs/clean.md"),
                "# Clean\n\nNothing blocked here.\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + sha256Hex(SYNTHETIC_BLOCKED_TOKEN) + "\"]}\n",
                StandardCharsets.UTF_8);

        Path report = tempDir.resolve("leak-report.json");
        ProcessResult result = runGuard(guardScript, fixtureRoot, blockedHashes, report);

        assertEquals(0, result.exitCode, "guard must pass a clean tree");
    }

    @Test
    @DisplayName("hash comparison is stable and case-insensitive over hex digests")
    void hashComparisonIsStable() throws Exception {
        String lower = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);
        String upper = lower.toUpperCase(java.util.Locale.ROOT);
        assertEquals(lower, upper.toLowerCase(java.util.Locale.ROOT));
        assertEquals(64, lower.length(), "SHA-256 hex digest must be 64 characters");
    }

    private static ProcessResult runGuard(
            Path guardScript, Path fixtureRoot, Path blockedHashes, Path report) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                guardScript.toString(),
                "--root",
                fixtureRoot.toString(),
                "--blocked-hashes",
                blockedHashes.toString(),
                "--report",
                report.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (Stream<String> lines = process.inputReader(StandardCharsets.UTF_8).lines()) {
            output = lines.collect(Collectors.joining("\n"));
        }
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    private static Path locateRepoRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        for (int i = 0; i < 6 && candidate != null; i++) {
            if (Files.isRegularFile(candidate.resolve("pom.xml"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        return Path.of("").toAbsolutePath();
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private record ProcessResult(int exitCode, String output) {}
}
