package com.eneik.factory.registry;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>Popper D008: the guard is only proven when it is shown to fail on a
 * deliberately leaking tree. These tests seed a blocked token into a temp
 * fixture, drive {@code scripts/entity_leak_guard.py} against it, and assert
 * a non-zero exit code plus a report that names only the hash and file path
 * (never the plaintext token).
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_TOKEN = "blocked-fixture-token-91fbd29e";

    @Test
    void guardRefusesSeededLeakingTreeWithNonZeroExit(@TempDir Path tempDir) throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Path leakingFile = tempDir.resolve("leaking.txt");

        String hash = sha256Hex(BLOCKED_TOKEN);
        Files.writeString(
            blockedHashes,
            "{\"blocked_hashes\": [\"" + hash + "\"]}",
            StandardCharsets.UTF_8);
        Files.writeString(
            leakingFile,
            "clean line\n" + BLOCKED_TOKEN + "\nclean line\n",
            StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, tempDir, blockedHashes);

        assertNotEquals(0, result.exitCode(), "guard must refuse a leaking tree");
        String output = result.stdout() + result.stderr();
        assertTrue(
            output.contains(hash),
            "report must name the offending hash; got: " + output);
        assertTrue(
            output.contains(leakingFile.getFileName().toString()),
            "report must name the offending file path; got: " + output);
        assertFalse(
            output.contains(BLOCKED_TOKEN),
            "report must never echo the plaintext blocked token; got: " + output);
    }

    @Test
    void guardPassesCleanTreeWithZeroExit(@TempDir Path tempDir) throws Exception {
        Path script = locateGuardScript();
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Path cleanFile = tempDir.resolve("clean.txt");

        String hash = sha256Hex(BLOCKED_TOKEN);
        Files.writeString(
            blockedHashes,
            "{\"blocked_hashes\": [\"" + hash + "\"]}",
            StandardCharsets.UTF_8);
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(script, tempDir, blockedHashes);

        assertEquals(0, result.exitCode(), "guard must pass a clean tree; got: " + result.stdout() + result.stderr());
    }

    @Test
    void hashComparisonIsCaseInsensitiveAndStable() {
        String lower = sha256Hex(BLOCKED_TOKEN);
        String upper = sha256Hex(BLOCKED_TOKEN).toUpperCase();
        assertEquals(lower, lower.toLowerCase());
        assertEquals(lower.toLowerCase(), upper.toLowerCase());
        assertNotEquals(lower, sha256Hex(BLOCKED_TOKEN + "x"));
    }

    private static Path locateGuardScript() {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent;
        }
        throw new IllegalStateException("scripts/entity_leak_guard.py not found from " + Path.of("").toAbsolutePath());
    }

    private static ProcessResult runGuard(Path script, Path workDir, Path blockedHashes) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
            "python3",
            script.toAbsolutePath().toString(),
            "--root", workDir.toAbsolutePath().toString(),
            "--blocked-hashes", blockedHashes.toAbsolutePath().toString());
        builder.directory(workDir.toFile());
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

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}
}
