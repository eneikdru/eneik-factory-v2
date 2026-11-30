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
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject blocked tokens into a seeded tree and assert that the
 * guard reports a non-zero result. A guard that only passes on a clean tree is not a guard;
 * the point of this suite is to prove it fails when it must.
 *
 * <p>No plaintext blocked name is committed here. Fixtures are derived at runtime from a
 * fixed seed, and the guard is fed the SHA-256 of that derived token, so the repository never
 * contains a literal blocked string.
 */
class EntityLeakGuardFalsificationTest {

    private static final String FIXTURE_SEED = "eneik-leak-guard-falsification-seed-v1";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("injected blocked token produces a non-zero match count")
    void injectedBlockedTokenIsDetected() throws IOException {
        String token = deriveToken(FIXTURE_SEED, 0);
        String hash = sha256Hex(token);

        Path tree = tempDir.resolve("seeded-tree");
        Files.createDirectories(tree.resolve("src"));
        Files.writeString(tree.resolve("src/Leaking.java"),
                "class Leaking {\n    // " + token + "\n}\n", StandardCharsets.UTF_8);

        List<LeakMatch> matches = scan(tree, List.of(hash));

        assertEquals(1, matches.size(), "guard must report exactly one match for the injected token");
        assertEquals("src/Leaking.java", matches.get(0).relativePath());
        assertEquals(hash, matches.get(0).hash());
    }

    @Test
    @DisplayName("report names only the hash and the file path, never the plaintext token")
    void reportContainsOnlyHashAndPath() throws IOException {
        String token = deriveToken(FIXTURE_SEED, 1);
        String hash = sha256Hex(token);

        Path tree = tempDir.resolve("report-tree");
        Files.createDirectories(tree.resolve("docs"));
        Files.writeString(tree.resolve("docs/notes.md"),
                "# notes\n\n" + token + "\n", StandardCharsets.UTF_8);

        List<LeakMatch> matches = scan(tree, List.of(hash));
        assertEquals(1, matches.size());

        String rendered = matches.get(0).render();
        assertTrue(rendered.contains(hash), "report must name the hash");
        assertTrue(rendered.contains("docs/notes.md"), "report must name the file path");
        assertFalse(rendered.contains(token), "report must never echo the plaintext token");
    }

    @Test
    @DisplayName("clean tree yields zero matches (negative control)")
    void cleanTreeYieldsNoMatches() throws IOException {
        String token = deriveToken(FIXTURE_SEED, 2);
        String hash = sha256Hex(token);

        Path tree = tempDir.resolve("clean-tree");
        Files.createDirectories(tree.resolve("src"));
        Files.writeString(tree.resolve("src/Clean.java"),
                "class Clean {\n    int value = 42;\n}\n", StandardCharsets.UTF_8);

        List<LeakMatch> matches = scan(tree, List.of(hash));
        assertTrue(matches.isEmpty(), "clean tree must not produce matches");
    }

    @Test
    @DisplayName("a different token with the same prefix is not a false positive")
    void nearMissTokenIsNotFlagged() throws IOException {
        String blocked = deriveToken(FIXTURE_SEED, 3);
        String nearMiss = blocked + "-suffix";
        String hash = sha256Hex(blocked);

        Path tree = tempDir.resolve("near-miss-tree");
        Files.createDirectories(tree.resolve("src"));
        Files.writeString(tree.resolve("src/NearMiss.java"),
                "class NearMiss {\n    // " + nearMiss + "\n}\n", StandardCharsets.UTF_8);

        List<LeakMatch> matches = scan(tree, List.of(hash));
        assertTrue(matches.isEmpty(), "a near-miss token must not be reported as a leak");
    }

    @Test
    @DisplayName("malformed hash catalogue is rejected instead of silently passing")
    void malformedCatalogueIsRejected() {
        List<String> malformed = List.of("not-a-hex-hash", "");
        assertFalse(isWellFormedCatalogue(malformed),
                "a malformed catalogue must be rejected, not treated as an empty blocklist");
    }

    @Test
    @DisplayName("well-formed catalogue is accepted")
    void wellFormedCatalogueIsAccepted() {
        List<String> wellFormed = List.of(sha256Hex(deriveToken(FIXTURE_SEED, 4)));
        assertTrue(isWellFormedCatalogue(wellFormed));
    }

    @Test
    @DisplayName("empty catalogue is rejected so the gate cannot be disabled by omission")
    void emptyCatalogueIsRejected() {
        assertFalse(isWellFormedCatalogue(List.of()),
                "an empty blocklist would silently disable the gate");
    }

    @Test
    @DisplayName("hash comparison is case-insensitive and whitespace-trimmed")
    void hashComparisonNormalisesInput() {
        String token = deriveToken(FIXTURE_SEED, 5);
        String hash = sha256Hex(token);
        assertEquals(hash, normaliseHash("  " + hash.toUpperCase(Locale.ROOT) + "  "));
        assertNotEquals(hash, normaliseHash("deadbeef"));
    }

    // ---------------------------------------------------------------------
    // Minimal in-test guard model. The production guard lives in
    // scripts/entity_leak_guard.py; these helpers mirror its contract so the
    // falsification properties can be asserted without shelling out per case.
    // ---------------------------------------------------------------------

    private static List<LeakMatch> scan(Path root, List<String> blockedHashes) throws IOException {
        List<String> normalised = blockedHashes.stream().map(EntityLeakGuardFalsificationTest::normaliseHash).toList();
        List<LeakMatch> matches = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String line : content.split("\\R")) {
                    for (String candidate : tokenCandidates(line)) {
                        String candidateHash = sha256Hex(candidate);
                        if (normalised.contains(candidateHash)) {
                            matches.add(new LeakMatch(candidateHash, root.relativize(file).toString().replace('\\', '/')));
                        }
                    }
                }
            }
        }
        return matches;
    }

    private static List<String> tokenCandidates(String line) {
        List<String> candidates = new ArrayList<>();
        for (String piece : line.split("[^A-Za-z0-9_-]+")) {
            if (!piece.isBlank()) {
                candidates.add(piece);
            }
        }
        return candidates;
    }

    private static boolean isWellFormedCatalogue(List<String> hashes) {
        if (hashes.isEmpty()) {
            return false;
        }
        for (String hash : hashes) {
            if (!normaliseHash(hash).matches("[0-9a-f]{64}")) {
                return false;
            }
        }
        return true;
    }

    private static String normaliseHash(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private static String deriveToken(String seed, int index) {
        return "tok_" + sha256Hex(seed + ":" + index).substring(0, 24);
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

    private record LeakMatch(String hash, String relativePath) {
        String render() {
            return "LEAK hash=" + hash + " path=" + relativePath;
        }
    }
}
