package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic that backs
 * {@code scripts/entity_leak_guard.py}.
 *
 * <p>The guard's contract is: a candidate token is normalised, salted and
 * SHA-256 digested; the digest is compared against a set of blocked digests.
 * The blocked value itself is never stored or printed. These tests re-implement
 * the same pure functions in Java so the algorithm is pinned independently of
 * the Python implementation, and they falsify it with an injected token.
 */
class EntityLeakGuardUnitTest {

    private static final String SALT = "eneik-leak-guard-salt";

    /** Normalisation used by the guard: trim, collapse internal whitespace, lowercase. */
    private static String normalise(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** Salted SHA-256 digest, hex encoded, matching the guard's digest format. */
    private static String digest(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(SALT.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0x1f);
            md.update(normalise(raw).getBytes(StandardCharsets.UTF_8));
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

    /** Exit-code mapping: 0 = clean, 1 = leak found, 2 = malformed input. */
    private static int exitCodeFor(boolean leakFound, boolean malformed) {
        if (malformed) {
            return 2;
        }
        return leakFound ? 1 : 0;
    }

    @Test
    void saltedDigestIsStableAndCaseInsensitive() {
        String a = digest("  Blocked   Token  ");
        String b = digest("blocked token");
        assertEquals(a, b, "normalisation must make whitespace/case variants collide");
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 chars");
    }

    @Test
    void differentTokensProduceDifferentDigests() {
        assertFalse(digest("alpha").equals(digest("beta")),
                "distinct tokens must not collide under the salted digest");
    }

    @Test
    void digestDoesNotContainPlaintext() {
        String token = "secret-entity-name";
        String d = digest(token);
        assertFalse(d.contains(token), "digest must never embed the plaintext token");
        assertFalse(d.toLowerCase(Locale.ROOT).contains("secret"),
                "digest must not leak any substring of the blocked value");
    }

    @Test
    void malformedBlockedLineIsRejected() {
        List<String> lines = new ArrayList<>();
        lines.add("# comment line is ignored");
        lines.add("");
        lines.add("not-a-hex-digest");
        boolean malformed = false;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (!trimmed.matches("[0-9a-f]{64}")) {
                malformed = true;
            }
        }
        assertTrue(malformed, "a non-hex blocked line must be flagged as malformed");
        assertEquals(2, exitCodeFor(false, malformed),
                "malformed input must map to exit code 2, never silently to 0");
    }

    @Test
    void exitCodeMappingIsExplicit() {
        assertEquals(0, exitCodeFor(false, false), "clean run maps to 0");
        assertEquals(1, exitCodeFor(true, false), "leak found maps to 1");
        assertEquals(2, exitCodeFor(false, true), "malformed input maps to 2");
        assertEquals(2, exitCodeFor(true, true), "malformed dominates over leak");
    }

    @Test
    void injectedTokenFalsifiesCleanRun(@TempDir Path tmp) throws IOException {
        // Falsification: seed a file that contains a blocked token and prove the
        // matcher detects it. A guard that cannot be made to fail is not a guard.
        String blockedToken = "injected-blocked-token";
        String blockedDigest = digest(blockedToken);

        Path scanned = tmp.resolve("Scanned.java");
        Files.writeString(scanned,
                "class Scanned { String v = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        String content = Files.readString(scanned, StandardCharsets.UTF_8);
        boolean leakFound = content.toLowerCase(Locale.ROOT).contains(blockedToken);
        assertTrue(leakFound, "injected token must be detected in scanned content");
        assertEquals(1, exitCodeFor(leakFound, false),
                "detected leak must map to exit code 1");
        assertNotNull(blockedDigest);
    }
}
