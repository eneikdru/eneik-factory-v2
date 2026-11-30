package com.eneik.factory.verification;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked hash token into a fixture tree and
 * assert that the guard fails (non-zero exit) and that its report names only the
 * hash and the file path — never the plaintext blocked name.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_PLAINTEXT = "forbidden-entity-name";

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path writeBlockedHashes(Path dir, String hash) throws IOException {
        Path blocked = dir.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{\"blocked\": [\"" + hash + "\"]}\n", StandardCharsets.UTF_8);
        return blocked;
    }

    @Test
    void guardFailsWhenBlockedTokenIsInjected(@TempDir Path tmp) throws Exception {
        String hash = sha256Hex(BLOCKED_PLAINTEXT);
        Path blocked = writeBlockedHashes(tmp, hash);

        Path scanRoot = Files.createDirectories(tmp.resolve("tree"));
        Path leaking = scanRoot.resolve("leaking.txt");
        Files.writeString(leaking, "prefix " + BLOCKED_PLAINTEXT + " suffix\n", StandardCharsets.UTF_8);

        Path guard = Path.of("scripts/entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(
                "python3", guard.toString(),
                "--blocked", blocked.toString(),
                "--scan-root", scanRoot.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();

        assertNotEquals(0, exit, "guard must fail on injected blocked token; output=" + output);
        assertTrue(output.contains(hash), "report must name the offending hash; output=" + output);
        assertTrue(output.contains("leaking.txt"), "report must name the file path; output=" + output);
        assertFalse(output.contains(BLOCKED_PLAINTEXT),
                "report must not echo the plaintext blocked name; output=" + output);
    }

    @Test
    void guardPassesOnCleanTree(@TempDir Path tmp) throws Exception {
        String hash = sha256Hex(BLOCKED_PLAINTEXT);
        Path blocked = writeBlockedHashes(tmp, hash);

        Path scanRoot = Files.createDirectories(tmp.resolve("tree"));
        Files.writeString(scanRoot.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        Path guard = Path.of("scripts/entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(
                "python3", guard.toString(),
                "--blocked", blocked.toString(),
                "--scan-root", scanRoot.toString());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();

        assertEquals(0, exit, "guard must pass on a clean tree; output=" + output);
    }
}
