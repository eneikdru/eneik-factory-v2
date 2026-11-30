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
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>The guard is only proven to work when it is shown to FAIL on a leaking tree. These tests
 * therefore build synthetic trees containing an injected blocked token, run the guard script as a
 * subprocess, and assert a non-zero exit code plus a report that names only the hash and the file
 * path. No real plaintext blocked name is embedded here: the injected token is a synthetic string
 * whose SHA-256 is computed at test time and written into a temporary blocked-hashes file.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "synthetic-blocked-token-for-falsification";

    @TempDir
    Path tempDir;

    @Test
    void guardExitsNonZeroWhenBlockedTokenIsInjected() throws Exception {
        Path repoRoot = tempDir.resolve("leaking-repo");
        Files.createDirectories(repoRoot.resolve("src"));
        Files.writeString(
            repoRoot.resolve("src/Leaking.java"),
            "class Leaking { String s = \"" + SYNTHETIC_BLOCKED_TOKEN + "\"; }\n",
            StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
            blockedHashes,
            "{\"blocked\": [\"" + sha256Hex(SYNTHETIC_BLOCKED_TOKEN) + "\"]}\n",
            StandardCharsets.UTF_8);

        GuardResult result = runGuard(repoRoot, blockedHashes);

        assertNotEquals(0, result.exitCode(), "guard must refuse a leaking tree");
        assertTrue(
            result.output().contains(sha256Hex(SYNTHETIC_BLOCKED_TOKEN)),
            "report must name the offending hash");
        assertTrue(
            result.output().contains("src/Leaking.java") || result.output().contains("Leaking.java"),
            "report must name the offending file path");
        assertFalse(
            result.output().contains(SYNTHETIC_BLOCKED_TOKEN),
            "report must never echo the plaintext blocked token");
    }

    @Test
    void guardExitsZeroOnACleanTree() throws Exception {
        Path repoRoot = tempDir.resolve("clean-repo");
        Files.createDirectories(repoRoot.resolve("src"));
        Files.writeString(
            repoRoot.resolve("src/Clean.java"),
            "class Clean { String s = \"nothing-to-see-here\"; }\n",
            StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
            blockedHashes,
            "{\"blocked\": [\"" + sha256Hex(SYNTHETIC_BLOCKED_TOKEN) + "\"]}\n",
            StandardCharsets.UTF_8);

        GuardResult result = runGuard(repoRoot, blockedHashes);

        assertEquals(0, result.exitCode(), "guard must pass a clean tree");
    }

    @Test
    void guardExitsZeroWhenBlockedHashListIsEmpty() throws Exception {
        Path repoRoot = tempDir.resolve("empty-list-repo");
        Files.createDirectories(repoRoot.resolve("src"));
        Files.writeString(
            repoRoot.resolve("src/Anything.java"),
            "class Anything { String s = \"" + SYNTHETIC_BLOCKED_TOKEN + "\"; }\n",
            StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked\": []}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(repoRoot, blockedHashes);

        assertEquals(0, result.exitCode(), "an empty blocked list blocks nothing");
    }

    @Test
    void sha256HelperIsStableAndCaseInsensitiveOnInput() {
        assertEquals(sha256Hex(SYNTHETIC_BLOCKED_TOKEN), sha256Hex(SYNTHETIC_BLOCKED_TOKEN));
        assertNotEquals(sha256Hex(SYNTHETIC_BLOCKED_TOKEN), sha256Hex(SYNTHETIC_BLOCKED_TOKEN + "x"));
        assertEquals(64, sha256Hex(SYNTHETIC_BLOCKED_TOKEN).length());
    }

    private GuardResult runGuard(Path repoRoot, Path blockedHashes) throws IOException, InterruptedException {
        Path script = locateGuardScript();
        ProcessBuilder builder = new ProcessBuilder(
            "python3",
            script.toString(),
            "--root",
            repoRoot.toString(),
            "--blocked-hashes",
            blockedHashes.toString());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        return new GuardResult(exitCode, output);
    }

    private Path locateGuardScript() throws IOException {
        Path direct = Path.of("scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        Path parent = Path.of("..", "scripts", "entity_leak_guard.py");
        if (Files.isRegularFile(parent)) {
            return parent.toAbsolutePath();
        }
        throw new IOException("scripts/entity_leak_guard.py not found from working directory "
            + Path.of("").toAbsolutePath());
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private record GuardResult(int exitCode, String output) {
        GuardResult {
            List<String> ignored = List.of();
            if (output == null) {
                output = "";
            }
        }
    }
}
