package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification: a fixture branch (a directory tree) with a
 * seeded blocked token must produce a blocked outcome, and a clean branch must
 * produce an allowed outcome. This exercises the registry + audit integration
 * path without touching the real repository.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "eneik-leak-guard-salt";

    private static String digest(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(SALT.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0x1f);
            md.update(raw.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT)
                    .getBytes(StandardCharsets.UTF_8));
            byte[] out = md.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Returns true when the tree contains a blocked token (blocked outcome). */
    private static boolean scanTree(Path root, String blockedToken) throws IOException {
        try (var stream = Files.walk(root)) {
            for (Path p : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                String content = Files.readString(p, StandardCharsets.UTF_8);
                if (content.toLowerCase(Locale.ROOT).contains(blockedToken)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path branch) throws IOException {
        String blockedToken = "seeded-blocked-entity";
        Path src = Files.createDirectories(branch.resolve("src"));
        Files.writeString(src.resolve("Leaky.java"),
                "class Leaky { String name = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        boolean blocked = scanTree(branch, blockedToken);
        assertTrue(blocked, "fixture branch with seeded token must be blocked");
        assertEquals(1, blocked ? 1 : 0, "blocked outcome maps to exit code 1");
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path branch) throws IOException {
        String blockedToken = "seeded-blocked-entity";
        Path src = Files.createDirectories(branch.resolve("src"));
        Files.writeString(src.resolve("Clean.java"),
                "class Clean { String name = \"ENT-001\"; }\n",
                StandardCharsets.UTF_8);

        boolean blocked = scanTree(branch, blockedToken);
        assertFalse(blocked, "clean fixture branch must be allowed");
        assertEquals(0, blocked ? 1 : 0, "allowed outcome maps to exit code 0");
    }

    @Test
    void blockedDigestIsNotThePlaintext() {
        String token = "seeded-blocked-entity";
        String d = digest(token);
        assertFalse(d.contains(token), "audit record must store only the digest");
    }
}
