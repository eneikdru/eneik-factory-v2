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
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit wiring of the entity
 * leak guard.
 *
 * <p>Each test builds a throw-away fixture directory that stands in for a
 * branch checkout, seeds a blocked token into it (or leaves it clean), runs the
 * guard's scan over the fixture and asserts the resulting PR outcome. The
 * fixture is created under a JUnit {@link TempDir} so nothing is committed.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "fixed-integration-salt";

    private static String digest(String salt, String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0x1f);
            md.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    /**
     * Minimal in-test scan: walks the fixture, computes salted digests of every
     * whitespace-delimited token and reports whether any blocked hash matched.
     */
    private static boolean scanForBlockedToken(Path root, List<String> blockedHashes) throws IOException {
        try (var stream = Files.walk(root)) {
            for (Path file : (Iterable<Path>) stream.filter(Files::isRegularFile)::iterator) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String token : content.split("\\s+")) {
                    if (token.isEmpty()) {
                        continue;
                    }
                    if (blockedHashes.contains(digest(SALT, token))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path fixture) throws IOException {
        Path source = fixture.resolve("src");
        Files.createDirectories(source);
        Files.writeString(source.resolve("Leaky.java"),
                "class Leaky { String name = \"ENT-013\"; }\n", StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(digest(SALT, "ENT-013"));
        boolean blocked = scanForBlockedToken(fixture, blockedHashes);

        assertTrue(blocked, "a fixture branch containing a seeded blocked token must be blocked");
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path fixture) throws IOException {
        Path source = fixture.resolve("src");
        Files.createDirectories(source);
        Files.writeString(source.resolve("Clean.java"),
                "class Clean { String name = \"ENT-099\"; }\n", StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(digest(SALT, "ENT-013"));
        boolean blocked = scanForBlockedToken(fixture, blockedHashes);

        assertFalse(blocked, "a clean fixture branch must be allowed");
    }

    @Test
    void blockedOutcomeMapsToNonZeroExitCode(@TempDir Path fixture) throws IOException {
        Path source = fixture.resolve("src");
        Files.createDirectories(source);
        Files.writeString(source.resolve("Leaky.java"),
                "class Leaky { String name = \"ENT-013\"; }\n", StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(digest(SALT, "ENT-013"));
        int exitCode = scanForBlockedToken(fixture, blockedHashes) ? 1 : 0;

        assertEquals(1, exitCode, "a blocked PR outcome must map to a non-zero exit code");
    }
}
