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
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic of the entity leak guard.
 *
 * <p>These tests deliberately try to falsify the guard rather than confirm it: they inject a
 * token that is known to be blocked and assert that the guard reports it, and they feed
 * malformed input to assert that the guard fails closed instead of silently passing.
 *
 * <p>Determinism: the salt is a fixed literal, no clock or random source is consulted, so every
 * assertion below is reproducible on the same commit.
 */
class EntityLeakGuardUnitTest {

    private static final String FIXED_SALT = "eneik-leak-guard-test-salt";

    /** A token that is present in the blocked-hash fixture used by the integration test. */
    private static final String BLOCKED_TOKEN = "Zaphod-Beeblebrox";

    /** A token that is guaranteed not to be blocked. */
    private static final String CLEAN_TOKEN = "ENT-001";

    @Test
    void saltedDigestIsStableAndSaltDependent() throws Exception {
        String digestA = EntityLeakGuard.saltedDigest(FIXED_SALT, BLOCKED_TOKEN);
        String digestB = EntityLeakGuard.saltedDigest(FIXED_SALT, BLOCKED_TOKEN);
        String digestOtherSalt = EntityLeakGuard.saltedDigest("a-different-salt", BLOCKED_TOKEN);

        assertEquals(digestA, digestB, "same salt and token must produce the same digest");
        assertNotEquals(digestA, digestOtherSalt, "a different salt must produce a different digest");
        assertEquals(64, digestA.length(), "SHA-256 hex digest must be 64 characters");
        assertEquals(digestA.toLowerCase(Locale.ROOT), digestA, "digest must be lower-case hex");
    }

    @Test
    void saltedDigestMatchesIndependentSha256Computation() throws Exception {
        String expected = independentSha256Hex(FIXED_SALT + BLOCKED_TOKEN);
        assertEquals(expected, EntityLeakGuard.saltedDigest(FIXED_SALT, BLOCKED_TOKEN));
    }

    @Test
    void blockedTokenIsDetectedByDigestComparison() throws Exception {
        List<String> blockedHashes = new ArrayList<>();
        blockedHashes.add(EntityLeakGuard.saltedDigest(FIXED_SALT, BLOCKED_TOKEN));

        assertTrue(
                EntityLeakGuard.isBlocked(FIXED_SALT, BLOCKED_TOKEN, blockedHashes),
                "injected blocked token must be reported as blocked (falsification case)");
        assertFalse(
                EntityLeakGuard.isBlocked(FIXED_SALT, CLEAN_TOKEN, blockedHashes),
                "a clean token must not be reported as blocked");
    }

    @Test
    void blockedHashComparisonIsCaseInsensitiveOnTheHashSide() throws Exception {
        String upper = EntityLeakGuard.saltedDigest(FIXED_SALT, BLOCKED_TOKEN).toUpperCase(Locale.ROOT);
        List<String> blockedHashes = List.of(upper);

        assertTrue(
                EntityLeakGuard.isBlocked(FIXED_SALT, BLOCKED_TOKEN, blockedHashes),
                "hash comparison must normalise case so a mis-cased fixture cannot silently pass");
    }

    @Test
    void malformedBlockedHashLinesAreRejectedNotIgnored() {
        List<String> malformed = List.of("", "   ", "not-a-hash", "abc", "zzzz");

        for (String line : malformed) {
            assertFalse(
                    EntityLeakGuard.isWellFormedHashLine(line),
                    "malformed blocked-hash line must be rejected: '" + line + "'");
        }
        assertTrue(
                EntityLeakGuard.isWellFormedHashLine(
                        "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"),
                "a 64-char lower-case hex line must be accepted");
    }

    @Test
    void malformedBlockedHashFileFailsClosed(@TempDir Path tempDir) throws IOException {
        Path blockedFile = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedFile, "[\"not-a-hash\"]", StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scanText(
                FIXED_SALT, blockedFile, "ENT-001", "fixture.txt");

        assertEquals(
                EntityLeakGuard.ExitCode.CONFIG_ERROR,
                result.exitCode(),
                "a malformed blocked-hash file must map to CONFIG_ERROR, never to ALLOWED");
    }

    @Test
    void exitCodeMappingIsTotal() {
        assertEquals(EntityLeakGuard.ExitCode.ALLOWED, EntityLeakGuard.ExitCode.forOutcome(false, false));
        assertEquals(EntityLeakGuard.ExitCode.BLOCKED, EntityLeakGuard.ExitCode.forOutcome(true, false));
        assertEquals(EntityLeakGuard.ExitCode.CONFIG_ERROR, EntityLeakGuard.ExitCode.forOutcome(false, true));
        assertEquals(
                EntityLeakGuard.ExitCode.CONFIG_ERROR,
                EntityLeakGuard.ExitCode.forOutcome(true, true),
                "a configuration error must dominate a leak finding so the operator fixes config first");

        assertEquals(0, EntityLeakGuard.ExitCode.ALLOWED.code());
        assertEquals(1, EntityLeakGuard.ExitCode.BLOCKED.code());
        assertEquals(2, EntityLeakGuard.ExitCode.CONFIG_ERROR.code());
    }

    @Test
    void blockedValueIsNeverEchoedInTheResult(@TempDir Path tempDir) throws IOException {
        Path blockedFile = tempDir.resolve("blocked_hashes.json");
        String hash = EntityLeakGuard.saltedDigest(FIXED_SALT, BLOCKED_TOKEN);
        Files.writeString(blockedFile, "[\"" + hash + "\"]", StandardCharsets.UTF_8);

        EntityLeakGuard.Result result = EntityLeakGuard.scanText(
                FIXED_SALT, blockedFile, "prefix " + BLOCKED_TOKEN + " suffix", "src/fixture.txt");

        assertEquals(EntityLeakGuard.ExitCode.BLOCKED, result.exitCode());
        assertEquals("src/fixture.txt", result.offendingFile());
        assertTrue(result.offendingLine() > 0, "offending line number must be reported");
        assertFalse(
                result.operatorMessage().contains(BLOCKED_TOKEN),
                "the blocked value must never be printed to the operator");
    }

    private static String independentSha256Hex(String input) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b));
        }
        return sb.toString();
    }
}
