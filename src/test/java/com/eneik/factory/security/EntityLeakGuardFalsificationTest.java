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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the entity leak guard.
 *
 * <p>These tests do not try to prove the guard passes on a clean tree. They deliberately
 * inject a blocked token into a seeded fixture tree and assert that the guard fails, that
 * the process exit code is non-zero, and that the emitted report names only the hash and
 * the file path - never the plaintext blocked name.
 *
 * <p>Every fixture is written into a JUnit {@link TempDir}; nothing is committed and no
 * assertion depends on a plaintext blocked name existing inside the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("injected blocked token makes the guard exit non-zero")
    void injectedBlockedTokenFailsTheGuard() throws Exception {
        Path repoRoot = repositoryRoot();
        Assumptions.assumeTrue(Files.isRegularFile(repoRoot.resolve(GUARD_SCRIPT)),
                "entity_leak_guard.py not present in this checkout");

        String blockedName = "ZetaQuasarProtocol";
        String blockedHash = sha256Hex(blockedName);

        Path fixtureRoot = tempDir.resolve("seeded-tree");
        Files.createDirectories(fixtureRoot.resolve("docs"));
        Files.writeString(fixtureRoot.resolve("docs/leaking-note.md"),
                "This note mentions " + blockedName + " in plain text.\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\"blocked_hashes\":[\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path report = tempDir.resolve("leak-report.json");

        ProcessResult result = runGuard(repoRoot, fixtureRoot, blockedHashes, report);

        assertNotEquals(0, result.exitCode,
                "guard must fail when a blocked token is injected; stdout=" + result.stdout);
        assertTrue(Files.isRegularFile(report), "guard must write a report on failure");

        String reportBody = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportBody.contains(blockedHash),
                "report must name the offending hash");
        assertTrue(reportBody.contains("docs/leaking-note.md") || reportBody.contains("leaking-note.md"),
                "report must name the offending file path");
        assertFalse(reportBody.contains(blockedName),
                "report must never echo the plaintext blocked name");
    }

    @Test
    @DisplayName("clean tree passes the guard with zero matches")
    void cleanTreePassesTheGuard() throws Exception {
        Path repoRoot = repositoryRoot();
        Assumptions.assumeTrue(Files.isRegularFile(repoRoot.resolve(GUARD_SCRIPT)),
                "entity_leak_guard.py not present in this checkout");

        Path fixtureRoot = tempDir.resolve("clean-tree");
        Files.createDirectories(fixtureRoot.resolve("docs"));
        Files.writeString(fixtureRoot.resolve("docs/clean-note.md"),
                "Nothing sensitive lives here.\n", StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked_hashes\":[]}", StandardCharsets.UTF_8);

        Path report = tempDir.resolve("clean-report.json");

        ProcessResult result = runGuard(repoRoot, fixtureRoot, blockedHashes, report);

        assertEquals(0, result.exitCode,
                "guard must pass on a clean tree; stderr=" + result.stderr);
    }

    @Test
    @DisplayName("hash comparison is stable and case-insensitive over hex")
    void hashComparisonIsStable() throws Exception {
        String blockedName = "ZetaQuasarProtocol";
        String lower = sha256Hex(blockedName);
        String upper = lower.toUpperCase(java.util.Locale.ROOT);

        assertEquals(lower, sha256Hex(blockedName), "hash must be deterministic");
        assertEquals(lower, upper.toLowerCase(java.util.Locale.ROOT),
                "hex comparison must normalise case");
        assertNotEquals(lower, sha256Hex(blockedName + "x"),
                "a different token must produce a different hash");
    }

    private ProcessResult runGuard(Path repoRoot, Path fixtureRoot, Path blockedHashes, Path report)
            throws IOException, InterruptedException {
        List<String> command = List.of(
                "python3",
                repoRoot.resolve(GUARD_SCRIPT).toString(),
                "--root", fixtureRoot.toString(),
                "--blocked-hashes", blockedHashes.toString(),
                "--report", report.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(false);
        Process process = builder.start();

        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static Path repositoryRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        while (candidate != null) {
            if (Files.isRegularFile(candidate.resolve(GUARD_SCRIPT))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        return Path.of("").toAbsolutePath();
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hashed = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hashed);
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
