package com.eneik.ontology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard gate.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and assert that
 * {@code scripts/entity_leak_guard.py} returns a non-zero exit code and reports only the hash and
 * file path. They also assert that a clean tree passes with zero matches. The tests never rely on
 * a plaintext blocked name existing inside the repository: the blocked token is derived at test
 * time from a fixed seed string and its SHA-256 hash is written into a temporary blocked-hashes
 * file, so the repository itself contains no plaintext blocked name.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SEED_TOKEN = "falsification-seed-token-do-not-ship";

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport(@TempDir Path tempDir)
            throws IOException, InterruptedException, NoSuchAlgorithmException {
        Path repoRoot = locateRepoRoot();
        Assumptions.assumeTrue(repoRoot != null, "repository root not found from working directory");
        Path guardScript = repoRoot.resolve("scripts/entity_leak_guard.py");
        Assumptions.assumeTrue(Files.isRegularFile(guardScript), "entity_leak_guard.py not present");

        String blockedHash = sha256Hex(SEED_TOKEN);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking_fixture.txt");
        Files.writeString(
                leakingFile,
                "prefix " + SEED_TOKEN + " suffix",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(guardScript, tempDir, blockedHashes);

        assertTrue(
                result.exitCode != 0,
                "guard must fail on injected blocked token, exit=" + result.exitCode
                        + " stdout=" + result.stdout + " stderr=" + result.stderr);
        assertTrue(
                result.stdout.contains(blockedHash) || result.stderr.contains(blockedHash),
                "report must name the blocked hash; stdout=" + result.stdout
                        + " stderr=" + result.stderr);
        assertTrue(
                result.stdout.contains("leaking_fixture.txt")
                        || result.stderr.contains("leaking_fixture.txt"),
                "report must name the leaking file path; stdout=" + result.stdout
                        + " stderr=" + result.stderr);
        assertFalse(
                result.stdout.contains(SEED_TOKEN) || result.stderr.contains(SEED_TOKEN),
                "report must not echo the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroMatches(@TempDir Path tempDir)
            throws IOException, InterruptedException, NoSuchAlgorithmException {
        Path repoRoot = locateRepoRoot();
        Assumptions.assumeTrue(repoRoot != null, "repository root not found from working directory");
        Path guardScript = repoRoot.resolve("scripts/entity_leak_guard.py");
        Assumptions.assumeTrue(Files.isRegularFile(guardScript), "entity_leak_guard.py not present");

        String blockedHash = sha256Hex(SEED_TOKEN);
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean_fixture.txt");
        Files.writeString(cleanFile, "nothing sensitive here", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(guardScript, tempDir, blockedHashes);

        assertEquals(
                0,
                result.exitCode,
                "guard must pass on clean tree, stdout=" + result.stdout
                        + " stderr=" + result.stderr);
        assertFalse(
                result.stdout.contains(blockedHash) || result.stderr.contains(blockedHash),
                "clean run must not report the blocked hash");
    }

    private static ProcessResult runGuard(Path guardScript, Path scanRoot, Path blockedHashes)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(guardScript.toAbsolutePath().toString());
        command.add("--root");
        command.add(scanRoot.toAbsolutePath().toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toAbsolutePath().toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static Path locateRepoRoot() {
        Path current = Paths.get("").toAbsolutePath();
        for (int i = 0; i < 6 && current != null; i++) {
            if (Files.isRegularFile(current.resolve("pom.xml"))
                    && Files.isDirectory(current.resolve("scripts"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static final class ProcessResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        ProcessResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
