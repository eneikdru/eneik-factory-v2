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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind entity leak guard.
 *
 * <p>These tests do not try to prove the guard passes on a clean tree. They try to
 * prove the guard FAILS when it must: a blocked token is injected into a fixture and
 * the guard is required to return a non-zero exit code and to emit a report that
 * names only the hash and the file path, never the plaintext token.
 *
 * <p>Determinism: the fixture content is fixed, the token is derived from a fixed
 * literal, and the assertion is made against the real subprocess exit code. No
 * random source, no wall-clock value and no generated identifier feeds any assertion.
 */
class EntityLeakGuardFalsificationTest {

    /** Fixed plaintext used only to derive a hash inside the test fixture. */
    private static final String FIXTURE_PLAINTEXT = "eneik-falsification-fixture-token";

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @Test
    @DisplayName("injected blocked hash token makes the guard exit non-zero")
    void injectedBlockedTokenIsCaught(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepoRoot();
        Assumptions.assumeTrue(repoRoot != null, "repository root with scripts/entity_leak_guard.py not found");

        String blockedHash = sha256Hex(FIXTURE_PLAINTEXT);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("seeded_leak.txt");
        Files.writeString(leakingFile, "prefix " + FIXTURE_PLAINTEXT + " suffix", StandardCharsets.UTF_8);

        Path report = tempDir.resolve("leak-report.json");

        ProcessResult result = runGuard(repoRoot, blockedHashes, tempDir, report);

        assertNotEquals(0, result.exitCode,
                "guard must fail when a blocked token is present; stdout=" + result.stdout
                        + " stderr=" + result.stderr);

        assertTrue(Files.exists(report), "guard must write a report file on a detected leak");
        String reportText = Files.readString(report, StandardCharsets.UTF_8);

        assertTrue(reportText.contains(blockedHash),
                "report must name the offending hash");
        assertTrue(reportText.contains("seeded_leak.txt"),
                "report must name the offending file path");
        assertFalse(reportText.contains(FIXTURE_PLAINTEXT),
                "report must never echo the plaintext blocked token");
    }

    @Test
    @DisplayName("clean tree makes the guard exit zero")
    void cleanTreePasses(@TempDir Path tempDir) throws Exception {
        Path repoRoot = locateRepoRoot();
        Assumptions.assumeTrue(repoRoot != null, "repository root with scripts/entity_leak_guard.py not found");

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked_hashes\": []}", StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing sensitive here", StandardCharsets.UTF_8);

        Path report = tempDir.resolve("clean-report.json");

        ProcessResult result = runGuard(repoRoot, blockedHashes, tempDir, report);

        assertEquals(0, result.exitCode,
                "guard must pass on a clean tree; stdout=" + result.stdout + " stderr=" + result.stderr);
    }

    private static ProcessResult runGuard(Path repoRoot, Path blockedHashes, Path scanRoot, Path report)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());
        command.add("--scan-root");
        command.add(scanRoot.toString());
        command.add("--report");
        command.add(report.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();

        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 120s");
        }

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), output);
    }

    private static Path locateRepoRoot() {
        Path candidate = Path.of("").toAbsolutePath();
        for (int depth = 0; depth < 6 && candidate != null; depth++) {
            if (Files.exists(candidate.resolve(GUARD_SCRIPT))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        return null;
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16));
            hex.append(Character.forDigit(b & 0xF, 16));
        }
        return hex.toString();
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private ProcessResult(int exitCode, String combinedOutput) {
            this.exitCode = exitCode;
            this.stdout = combinedOutput;
            this.stderr = combinedOutput;
        }
    }
}
