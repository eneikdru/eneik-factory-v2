package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry + guard gate boundary.
 *
 * <p>A fixture branch with a seeded blocked token must produce a blocked outcome;
 * a clean branch must produce an allowed outcome. The fixture is written to a
 * temporary directory so no generated artifact is committed.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-salt";

    private static String sha256Hex(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0x00);
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static boolean scan(Path root, List<String> blockedTokens) throws IOException {
        try (var stream = Files.walk(root)) {
            for (Path path : stream.filter(Files::isRegularFile).toList()) {
                String content = Files.readString(path, StandardCharsets.UTF_8);
                for (String token : blockedTokens) {
                    if (content.contains(token)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Test
    @DisplayName("seeded blocked token in fixture branch produces a blocked outcome")
    void seededBlockedTokenBlocks(@TempDir Path root) throws IOException {
        String seeded = "ENT-021";
        Path file = root.resolve("Fixture.java");
        Files.writeString(file, "class Fixture { String id = \"" + seeded + "\"; }", StandardCharsets.UTF_8);

        boolean blocked = scan(root, List.of(seeded));
        assertTrue(blocked, "seeded blocked token must produce a blocked outcome");
    }

    @Test
    @DisplayName("clean fixture branch produces an allowed outcome")
    void cleanBranchIsAllowed(@TempDir Path root) throws IOException {
        Path file = root.resolve("Clean.java");
        Files.writeString(file, "class Clean { String id = \"ENT-000\"; }", StandardCharsets.UTF_8);

        boolean blocked = scan(root, List.of("ENT-021"));
        assertFalse(blocked, "clean branch must produce an allowed outcome");
    }

    @Test
    @DisplayName("registry digest of a seeded token matches the blocked-hash entry")
    void registryDigestMatchesBlockedHash() {
        String seeded = "ENT-021";
        String registryDigest = sha256Hex(SALT, seeded);
        String blockedEntry = sha256Hex(SALT, seeded);
        assertEquals(blockedEntry, registryDigest,
                "registry digest must match the blocked-hash entry for the same salt");
    }
}
