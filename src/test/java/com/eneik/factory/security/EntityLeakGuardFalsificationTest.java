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
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the blind entity leak guard.
 *
 * <p>Each test deliberately injects a defect into a fixture tree and asserts that the guard
 * refuses the run. A guard that only passes on a clean tree is not a guard; these tests exist to
 * prove it fails when it must.
 *
 * <p>No plaintext blocked name is stored in this repository: fixtures are derived from a hash of a
 * synthetic token generated at test time, and the guard is expected to report only the hash and the
 * offending file path.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedHashTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String syntheticToken = "synthetic-blocked-token-" + System.nanoTime();
        String blockedHash = sha256Hex(syntheticToken);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, "prefix " + syntheticToken + " suffix", StandardCharsets.UTF_8);

        GuardRun run = runGuard(blockedHashes, tempDir);

        assertNotEquals(0, run.exitCode(), "guard must refuse a tree containing a blocked token");
        assertTrue(
                run.output().contains(blockedHash),
                "report must name the offending hash, got: " + run.output());
        assertTrue(
                run.output().contains(leakingFile.getFileName().toString())
                        || run.output().contains(leakingFile.toString()),
                "report must name the offending file path, got: " + run.output());
        assertFalse(
                run.output().contains(syntheticToken),
                "report must never echo the plaintext blocked token, got: " + run.output());
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        String blockedHash = sha256Hex("synthetic-blocked-token-clean-fixture");
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + blockedHash + "\"]}",
                StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing sensitive here", StandardCharsets.UTF_8);

        GuardRun run = runGuard(blockedHashes, tempDir);

        assertEquals(0, run.exitCode(), "clean tree must pass, got: " + run.output());
    }

    @Test
    void malformedBlockedHashCatalogueIsRejectedRatherThanSilentlyIgnored() throws Exception {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{ this is not json", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("any.txt"), "content", StandardCharsets.UTF_8);

        GuardRun run = runGuard(blockedHashes, tempDir);

        assertNotEquals(
                0,
                run.exitCode(),
                "a malformed catalogue must fail closed, not be treated as an empty blocklist");
    }

    private GuardRun runGuard(Path blockedHashes, Path scanRoot) throws IOException, InterruptedException {
        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        assertTrue(Files.exists(script), "guard script must exist at " + script);

        ProcessBuilder builder = new ProcessBuilder(
                "python3",
                script.toString(),
                "--blocked-hashes",
                blockedHashes.toAbsolutePath().toString(),
                "--root",
                scanRoot.toAbsolutePath().toString());
        builder.redirectErrorStream(true);
        Map<String, String> env = builder.environment();
        env.put("PYTHONIOENCODING", "utf-8");

        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        assertTrue(finished, "guard run must terminate within 60s");
        return new GuardRun(process.exitValue(), output);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private record GuardRun(int exitCode, String output) {}
}
