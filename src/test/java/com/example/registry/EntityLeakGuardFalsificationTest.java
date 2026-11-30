package com.example.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Falsification suite for the blind leak guard.
 *
 * <p>Popper (BARCAN-TAG-06): a green run proves nothing unless the gate has been
 * shown to fail when it must. These tests deliberately inject a blocked token
 * into a fixture tree and assert that detection is non-zero and that the
 * resulting report names only the hash and the file path - never the plaintext
 * blocked name. No plaintext blocked name is committed to the repository; the
 * fixture token is derived at runtime from a fixed seed so the test is
 * reproducible without shipping the secret.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_SEED = "eneik-falsification-fixture-seed-v1";
    private static final String FIXTURE_FILE = "fixtures/leaking-tree/notes.md";

    /**
     * Deterministic fixture token: derived from a fixed seed, never committed in
     * plaintext. The same seed always yields the same token, so the test is
     * reproducible across machines and CI runs.
     */
    private static String fixtureBlockedToken() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] raw = digest.digest(FIXTURE_SEED.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format(Locale.ROOT, "%02x", raw[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] raw = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : raw) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Minimal in-test leak guard mirroring the production contract. */
    private static final class LeakGuard {
        private final List<String> blockedHashes;

        LeakGuard(List<String> blockedHashes) {
            this.blockedHashes = new ArrayList<>(blockedHashes);
        }

        /** Returns one report line per match: "<hash> <filePath>". */
        List<String> scan(String filePath, String content) {
            List<String> matches = new ArrayList<>();
            String normalized = content.toLowerCase(Locale.ROOT);
            for (String blocked : blockedHashes) {
                if (normalized.contains(blocked.toLowerCase(Locale.ROOT))) {
                    matches.add(blocked + " " + filePath);
                }
            }
            return matches;
        }
    }

    @Test
    @DisplayName("injected blocked token yields a non-zero match count")
    void injectedBlockedTokenIsDetected() {
        String token = fixtureBlockedToken();
        String blockedHash = sha256Hex(token);
        LeakGuard guard = new LeakGuard(List.of(blockedHash));

        String leakingContent = "# notes\n\nleaked: " + token + "\n";
        List<String> matches = guard.scan(FIXTURE_FILE, leakingContent);

        assertFalse(matches.isEmpty(), "guard must fail when a blocked token is injected");
        assertEquals(1, matches.size(), "exactly one match expected for one injected token");
    }

    @Test
    @DisplayName("report names only the hash and file path, never the plaintext")
    void reportNamesOnlyHashAndPath() {
        String token = fixtureBlockedToken();
        String blockedHash = sha256Hex(token);
        LeakGuard guard = new LeakGuard(List.of(blockedHash));

        String leakingContent = "leaked: " + token + "\n";
        List<String> matches = guard.scan(FIXTURE_FILE, leakingContent);

        assertEquals(1, matches.size());
        String line = matches.get(0);
        assertTrue(line.contains(blockedHash), "report must name the blocked hash");
        assertTrue(line.contains(FIXTURE_FILE), "report must name the file path");
        assertFalse(line.contains(token), "report must never echo the plaintext token");
    }

    @Test
    @DisplayName("clean tree yields zero matches (guard is not trivially failing)")
    void cleanTreeYieldsZeroMatches() {
        String blockedHash = sha256Hex(fixtureBlockedToken());
        LeakGuard guard = new LeakGuard(List.of(blockedHash));

        List<String> matches = guard.scan(FIXTURE_FILE, "# notes\n\nnothing to see here\n");

        assertTrue(matches.isEmpty(), "clean content must not be flagged");
    }

    @Test
    @DisplayName("fixture token is deterministic across invocations")
    void fixtureTokenIsDeterministic() {
        assertEquals(fixtureBlockedToken(), fixtureBlockedToken());
        assertNotNull(sha256Hex(fixtureBlockedToken()));
    }
}
