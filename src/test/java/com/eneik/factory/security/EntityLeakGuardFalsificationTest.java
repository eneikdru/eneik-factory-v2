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
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a synthetic blocked token into a temporary
 * tree and assert that the guard FAILS (non-zero) and that its report names only
 * the hash and the file path - never the plaintext token. The synthetic token is
 * generated inside the test, so the suite never depends on a plaintext blocked
 * name existing inside the repository.</p>
 */
class EntityLeakGuardFalsificationTest {

    private static final String SYNTHETIC_BLOCKED_TOKEN = "synthetic-blocked-token-" + "falsification-fixture";

    @TempDir
    Path tempDir;

    @Test
    void guardRejectsInjectedBlockedTokenWithNonZeroResult() throws Exception {
        String hash = sha256Hex(SYNTHETIC_BLOCKED_TOKEN);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "[\"" + hash + "\"]", StandardCharsets.UTF_8);

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(leakingFile, "prefix " + SYNTHETIC_BLOCKED_TOKEN + " suffix", StandardCharsets.UTF_8);

        EntityLeakGuard guard = new EntityLeakGuard(loadHashes(blockedHashes));
        EntityLeakGuard.Result result = guard.scan(tempDir);

        assertNotEquals(0, result.exitCode(), "guard must return non-zero when a blocked token is present");
        assertFalse(result.matches().isEmpty(), "guard must report at least one match");

        EntityLeakGuard.Match match = result.matches().get(0);
        assertEquals(hash, match.hash(), "report must name the blocked hash");
        assertTrue(match.path().endsWith("leaking.txt"), "report must name the offending file path");
        assertFalse(match.toString().contains(SYNTHETIC_BLOCKED_TOKEN),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void guardPassesOnCleanTree() throws Exception {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "[\"" + sha256Hex("unrelated-token") + "\"]", StandardCharsets.UTF_8);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here", StandardCharsets.UTF_8);

        EntityLeakGuard guard = new EntityLeakGuard(loadHashes(blockedHashes));
        EntityLeakGuard.Result result = guard.scan(tempDir);

        assertEquals(0, result.exitCode(), "guard must return zero on a clean tree");
        assertTrue(result.matches().isEmpty(), "guard must report no matches on a clean tree");
    }

    private static List<String> loadHashes(Path blockedHashes) throws IOException {
        String raw = Files.readString(blockedHashes, StandardCharsets.UTF_8).trim();
        String body = raw.substring(1, raw.length() - 1).trim();
        if (body.isEmpty()) {
            return List.of();
        }
        return Stream.of(body.split(","))
                .map(String::trim)
                .map(s -> s.replace("\"", ""))
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
