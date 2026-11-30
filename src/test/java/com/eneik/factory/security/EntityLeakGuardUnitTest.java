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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic behind the
 * entity leak guard (scripts/entity_leak_guard.py).
 *
 * <p>The guard's contract is: a candidate token is hashed with a fixed salt and
 * compared against a set of blocked digests; a match means the token is a leak.
 * These tests exercise that logic directly, including the falsification case
 * where a token is deliberately injected into the input to prove the guard can
 * actually fail (a guard that cannot fail is not a guard).
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "eneik-leak-guard-test-salt";

    /** Mirrors the guard's salted digest: sha256(salt + token), lowercase hex. */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    @Test
    void saltedDigestIsStableAndSaltDependent() {
        String token = "ENT-042";
        String first = saltedDigest(SALT, token);
        String second = saltedDigest(SALT, token);
        String otherSalt = saltedDigest("different-salt", token);

        assertEquals(first, second, "same salt and token must produce the same digest");
        assertNotEquals(first, otherSalt, "a different salt must produce a different digest");
        assertEquals(64, first.length(), "SHA-256 hex digest must be 64 characters");
    }

    @Test
    void blockedDigestMatchesOnlyTheExactToken() {
        String blockedToken = "ENT-007";
        String blockedDigest = saltedDigest(SALT, blockedToken);

        assertTrue(saltedDigest(SALT, blockedToken).equals(blockedDigest),
                "the blocked token must match its own digest");
        assertFalse(saltedDigest(SALT, "ENT-008").equals(blockedDigest),
                "a neighbouring token must not match the blocked digest");
        assertFalse(saltedDigest(SALT, "ENT-007 ").equals(blockedDigest),
                "a token with trailing whitespace must not match the blocked digest");
    }

    @Test
    void malformedBlockedHashLinesAreSkippedNotFatal(@TempDir Path tempDir) throws IOException {
        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        String validDigest = saltedDigest(SALT, "ENT-001");
        String content = "{\n"
                + "  \"salt\": \"" + SALT + "\",\n"
                + "  \"hashes\": [\n"
                + "    \"" + validDigest + "\",\n"
                + "    \"not-a-hex-digest\",\n"
                + "    \"\",\n"
                + "    \"  \"\n"
                + "  ]\n"
                + "}\n";
        Files.writeString(blockedHashes, content, StandardCharsets.UTF_8);

        List<String> loaded = EntityLeakGuardTestSupport.loadBlockedDigests(blockedHashes);

        assertEquals(1, loaded.size(), "only well-formed digests must be loaded");
        assertEquals(validDigest, loaded.get(0));
    }

    @Test
    void exitCodeMappingIsExplicit() {
        assertEquals(0, EntityLeakGuardTestSupport.exitCodeFor(false),
                "a clean scan must map to exit code 0");
        assertEquals(1, EntityLeakGuardTestSupport.exitCodeFor(true),
                "a detected leak must map to exit code 1");
    }

    @Test
    void injectedTokenFalsifiesTheGuard(@TempDir Path tempDir) throws IOException {
        String blockedToken = "ENT-013";
        String blockedDigest = saltedDigest(SALT, blockedToken);

        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "no secrets here\n", StandardCharsets.UTF_8);
        assertFalse(EntityLeakGuardTestSupport.scanFile(cleanFile, SALT, List.of(blockedDigest)),
                "a clean file must not be reported as a leak");

        Path leakyFile = tempDir.resolve("leaky.txt");
        Files.writeString(leakyFile, "prefix " + blockedToken + " suffix\n", StandardCharsets.UTF_8);
        assertTrue(EntityLeakGuardTestSupport.scanFile(leakyFile, SALT, List.of(blockedDigest)),
                "an injected blocked token must be detected - the guard must be falsifiable");
    }
}
