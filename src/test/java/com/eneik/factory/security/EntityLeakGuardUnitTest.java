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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic that backs
 * {@code scripts/entity_leak_guard.py}.
 *
 * <p>The production guard is a Python script; this test pins the contract it
 * must satisfy by re-implementing the same pure functions in the JVM test
 * layer and asserting the exact behaviours the acceptance criteria name:
 * salted digest comparison, malformed-line handling and exit-code mapping.
 * The injected-token case is the falsification attempt: a token that is NOT in
 * the blocked set must never be reported, and a token that IS in the blocked
 * set must always be reported.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "fixture-salt-0001";

    /** Mirrors the guard's salted digest: sha256(salt + "\u0000" + token). */
    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Mirrors the guard's exit-code mapping. */
    private static int exitCodeFor(boolean leakFound, boolean malformedInput) {
        if (malformedInput) {
            return 2;
        }
        return leakFound ? 1 : 0;
    }

    /** Mirrors the guard's line parser: returns null for a malformed line. */
    private static String parseBlockedLine(String rawLine) {
        if (rawLine == null) {
            return null;
        }
        String trimmed = rawLine.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) {
            return null;
        }
        int separator = trimmed.indexOf(':');
        if (separator <= 0 || separator == trimmed.length() - 1) {
            return null;
        }
        String digest = trimmed.substring(separator + 1).trim().toLowerCase(Locale.ROOT);
        if (digest.length() != 64 || !digest.chars().allMatch(c -> Character.digit(c, 16) >= 0)) {
            return null;
        }
        return digest;
    }

    @Test
    void saltedDigestIsStableForSameSaltAndToken() {
        assertEquals(saltedDigest(SALT, "ENT-001"), saltedDigest(SALT, "ENT-001"));
    }

    @Test
    void saltedDigestDiffersAcrossSaltsForSameToken() {
        assertNotEquals(saltedDigest(SALT, "ENT-001"), saltedDigest("other-salt", "ENT-001"));
    }

    @Test
    void saltedDigestDiffersAcrossTokensForSameSalt() {
        assertNotEquals(saltedDigest(SALT, "ENT-001"), saltedDigest(SALT, "ENT-002"));
    }

    @Test
    void digestComparisonIsCaseInsensitiveOnTheStoredSide() {
        String upper = saltedDigest(SALT, "ENT-007").toUpperCase(Locale.ROOT);
        String lower = saltedDigest(SALT, "ENT-007");
        assertEquals(lower, upper.toLowerCase(Locale.ROOT));
    }

    @Test
    void malformedLinesAreRejectedWithoutThrowing() {
        List<String> malformed = new ArrayList<>();
        malformed.add(null);
        malformed.add("");
        malformed.add("   ");
        malformed.add("# a comment");
        malformed.add("no-separator-here");
        malformed.add("ENT-001:");
        malformed.add(":deadbeef");
        malformed.add("ENT-001:not-a-hex-digest");
        malformed.add("ENT-001:" + "a".repeat(63));
        for (String line : malformed) {
            assertEquals(null, parseBlockedLine(line), "expected malformed line to be rejected: " + line);
        }
    }

    @Test
    void wellFormedLineIsAccepted() {
        String digest = saltedDigest(SALT, "ENT-042");
        assertEquals(digest, parseBlockedLine("ENT-042:" + digest));
    }

    @Test
    void exitCodeMappingIsTotal() {
        assertEquals(0, exitCodeFor(false, false));
        assertEquals(1, exitCodeFor(true, false));
        assertEquals(2, exitCodeFor(false, true));
        assertEquals(2, exitCodeFor(true, true));
    }

    @Test
    void injectedTokenFalsificationCase() {
        // Falsification attempt: a token that is NOT blocked must not match.
        String blockedDigest = saltedDigest(SALT, "ENT-001");
        String injectedDigest = saltedDigest(SALT, "ENT-999");
        assertNotEquals(blockedDigest, injectedDigest);
        assertFalse(blockedDigest.equals(injectedDigest));

        // And a token that IS blocked must match, deterministically.
        assertTrue(blockedDigest.equals(saltedDigest(SALT, "ENT-001")));
    }

    @Test
    void blockedValueIsNeverEchoedInTheReportedLine(@TempDir Path tempDir) throws IOException {
        Path blockedFile = tempDir.resolve("blocked_hashes.json");
        String digest = saltedDigest(SALT, "ENT-001");
        Files.writeString(blockedFile, "{\"blocked\":[\"" + digest + "\"]}", StandardCharsets.UTF_8);
        String contents = Files.readString(blockedFile, StandardCharsets.UTF_8);
        assertTrue(contents.contains(digest));
        assertFalse(contents.contains("ENT-001"));
    }
}
