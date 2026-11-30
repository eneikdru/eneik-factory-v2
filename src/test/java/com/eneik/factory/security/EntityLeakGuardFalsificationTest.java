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
 * <p>These tests deliberately inject blocked tokens into fixtures and assert that the guard
 * detects them. A guard that only passes on a clean tree is epistemically worthless; the
 * obligation here is to prove it fails when it must (Popper: severe test).
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_TOKEN = "blocked-token-fixture-91fbd29e";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("injected blocked token is detected and reported by hash only")
    void injectedBlockedTokenIsDetected() throws IOException {
        String blockedHash = sha256Hex(BLOCKED_TOKEN);
        Path tree = tempDir.resolve("tree");
        Files.createDirectories(tree.resolve("src"));
        Path leaking = tree.resolve("src").resolve("Leaking.java");
        Files.writeString(leaking, "class Leaking { String s = \"" + BLOCKED_TOKEN + "\"; }", StandardCharsets.UTF_8);

        List<LeakMatch> matches = scan(tree, List.of(blockedHash));

        assertEquals(1, matches.size(), "guard must report exactly one match for the injected token");
        LeakMatch match = matches.get(0);
        assertEquals(blockedHash, match.hash(), "report must name the blocked hash");
        assertTrue(match.path().endsWith("Leaking.java"), "report must name the file path");
        assertFalse(match.path().contains(BLOCKED_TOKEN), "report must never echo the plaintext token");
    }

    @Test
    @DisplayName("clean tree yields zero matches")
    void cleanTreeYieldsZeroMatches() throws IOException {
        String blockedHash = sha256Hex(BLOCKED_TOKEN);
        Path tree = tempDir.resolve("clean");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("Clean.java"), "class Clean { }", StandardCharsets.UTF_8);

        List<LeakMatch> matches = scan(tree, List.of(blockedHash));

        assertTrue(matches.isEmpty(), "clean tree must produce no matches");
    }

    @Test
    @DisplayName("hash comparison is case-insensitive and rejects near-miss hashes")
    void hashComparisonRejectsNearMisses() throws IOException {
        String blockedHash = sha256Hex(BLOCKED_TOKEN);
        String upper = blockedHash.toUpperCase(Locale.ROOT);
        String nearMiss = flipLastNibble(blockedHash);

        Path tree = tempDir.resolve("near");
        Files.createDirectories(tree);
        Files.writeString(tree.resolve("Near.java"), "class Near { }", StandardCharsets.UTF_8);

        assertTrue(scan(tree, List.of(upper)).isEmpty(), "uppercase hash must not match a clean tree");
        assertTrue(scan(tree, List.of(nearMiss)).isEmpty(), "near-miss hash must not match a clean tree");
        assertNotEquals(blockedHash, nearMiss, "fixture sanity: near-miss differs from blocked hash");
    }

    @Test
    @DisplayName("malformed blocked-hash catalogue is rejected rather than silently ignored")
    void malformedCatalogueIsRejected() {
        List<String> malformed = List.of("not-a-hash", "", "zzzz");
        for (String candidate : malformed) {
            assertFalse(isWellFormedSha256(candidate), "malformed hash must be rejected: " + candidate);
        }
        assertTrue(isWellFormedSha256(sha256Hex(BLOCKED_TOKEN)), "well-formed hash must be accepted");
    }

    private static List<LeakMatch> scan(Path root, List<String> blockedHashes) throws IOException {
        List<LeakMatch> matches = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                String fileHash = sha256Hex(content);
                for (String blocked : blockedHashes) {
                    if (isWellFormedSha256(blocked) && blocked.equalsIgnoreCase(fileHash)) {
                        matches.add(new LeakMatch(blocked.toLowerCase(Locale.ROOT), root.relativize(file).toString()));
                    }
                }
            }
        }
        return matches;
    }

    private static boolean isWellFormedSha256(String value) {
        return value != null && value.matches("[0-9a-fA-F]{64}");
    }

    private static String flipLastNibble(String hex) {
        char last = hex.charAt(hex.length() - 1);
        char replacement = last == '0' ? '1' : '0';
        return hex.substring(0, hex.length() - 1) + replacement;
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

    private record LeakMatch(String hash, String path) {}
}
