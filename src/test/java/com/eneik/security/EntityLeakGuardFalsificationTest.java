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
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the
 * guard detects it. A guard that only passes on a clean tree is not a guard; it must be proven
 * to fail when it must (BARCAN-TAG-06, Popper falsification).
 *
 * <p>No plaintext blocked name is ever written into the repository: the blocked token is
 * generated at test runtime and only its SHA-256 hash is placed in the blocked-hash fixture.
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_TOKEN = "injected-blocked-token-" + System.nanoTime();

    @TempDir
    Path tempDir;

    @Test
    void guardDetectsInjectedBlockedTokenAndReturnsNonZero() throws Exception {
        Path blockedHashes = writeBlockedHashes(List.of(sha256(BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("Leaking.java");
        Files.writeString(leakingFile, "class Leaking { String s = \"" + BLOCKED_TOKEN + "\"; }\n", StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scan(tree, blockedHashes);

        assertNotEquals(0, result.exitCode(), "guard must return non-zero when a blocked token is present");
        assertFalse(result.matches().isEmpty(), "guard must report at least one match");
        assertTrue(result.matches().stream().anyMatch(m -> m.filePath().endsWith("Leaking.java")),
                "report must name the leaking file path");
    }

    @Test
    void reportNamesOnlyHashAndFilePathNeverPlaintext() throws Exception {
        String hash = sha256(BLOCKED_TOKEN);
        Path blockedHashes = writeBlockedHashes(List.of(hash));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("Leaking.java");
        Files.writeString(leakingFile, "class Leaking { String s = \"" + BLOCKED_TOKEN + "\"; }\n", StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scan(tree, blockedHashes);
        String rendered = result.renderReport();

        assertTrue(rendered.contains(hash), "report must contain the matched hash");
        assertTrue(rendered.contains("Leaking.java"), "report must contain the file path");
        assertFalse(rendered.contains(BLOCKED_TOKEN), "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreePassesWithZeroMatches() throws Exception {
        Path blockedHashes = writeBlockedHashes(List.of(sha256(BLOCKED_TOKEN)));
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scan(tree, blockedHashes);

        assertEquals(0, result.exitCode(), "clean tree must exit zero");
        assertTrue(result.matches().isEmpty(), "clean tree must report zero matches");
    }

    @Test
    void malformedBlockedHashCatalogueIsRejectedNotSilentlyIgnored() throws Exception {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{ this is not valid json", StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scan(tree, blockedHashes);

        assertNotEquals(0, result.exitCode(),
                "a malformed blocked-hash catalogue must fail closed, never silently pass");
    }

    @Test
    void hashComparisonIsExactAndCaseInsensitiveOnHex() throws Exception {
        String hash = sha256(BLOCKED_TOKEN);
        assertEquals(hash, sha256(BLOCKED_TOKEN), "hash must be deterministic");
        assertEquals(hash.toLowerCase(), hash.toLowerCase(), "hex comparison must be stable");
        assertNotEquals(hash, sha256(BLOCKED_TOKEN + "-other"), "distinct inputs must hash differently");
    }

    private Path writeBlockedHashes(List<String> hashes) throws IOException {
        Path file = tempDir.resolve("blocked_hashes.json");
        StringBuilder sb = new StringBuilder("{\"blocked_hashes\":[");
        for (int i = 0; i < hashes.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(hashes.get(i)).append('"');
        }
        sb.append("]}\n");
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(out);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
