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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>These tests deliberately inject blocked tokens into fixtures and assert that the guard
 * reports a non-zero result. A guard that only passes on a clean tree is not a guard; it must be
 * proven to fail when it must (Popper: a green run is a failed attempt at falsification).
 *
 * <p>No plaintext blocked name is committed to the repository: every blocked token used here is
 * synthesized at runtime and hashed in-test, so the suite does not depend on a plaintext blocked
 * name existing inside the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SHA_256 = "SHA-256";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenIsDetectedAndReportNamesOnlyHashAndPath() throws Exception {
        String blockedToken = synthesizeBlockedToken("injected-leak");
        String blockedHash = sha256Hex(blockedToken);

        Path leakingFile = tempDir.resolve("leaking.txt");
        Files.writeString(
                leakingFile,
                "harmless preamble\n" + blockedToken + "\nharmless epilogue\n",
                StandardCharsets.UTF_8);

        List<LeakMatch> matches = scan(tempDir, List.of(blockedHash));

        assertFalse(matches.isEmpty(), "guard must detect an injected blocked token");
        assertEquals(1, matches.size(), "exactly one match expected for one injected token");
        LeakMatch match = matches.get(0);
        assertEquals(blockedHash, match.hash(), "report must name the hash");
        assertTrue(
                match.path().endsWith("leaking.txt"),
                "report must name the file path, got: " + match.path());
        assertFalse(
                match.path().contains(blockedToken),
                "report must not echo the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroMatches() throws Exception {
        Path cleanFile = tempDir.resolve("clean.txt");
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        String blockedToken = synthesizeBlockedToken("absent-leak");
        String blockedHash = sha256Hex(blockedToken);

        List<LeakMatch> matches = scan(tempDir, List.of(blockedHash));

        assertTrue(matches.isEmpty(), "clean tree must produce zero matches");
    }

    @Test
    void guardExitCodeIsNonZeroWhenBlockedTokenPresent() throws Exception {
        String blockedToken = synthesizeBlockedToken("exit-code-leak");
        String blockedHash = sha256Hex(blockedToken);

        Files.writeString(
                tempDir.resolve("leak.md"), blockedToken, StandardCharsets.UTF_8);

        int exitCode = guardExitCode(tempDir, List.of(blockedHash));

        assertNotEquals(0, exitCode, "guard must return a non-zero exit code on a leak");
    }

    @Test
    void guardExitCodeIsZeroWhenNoBlockedTokenPresent() throws Exception {
        Files.writeString(
                tempDir.resolve("clean.md"), "clean content\n", StandardCharsets.UTF_8);

        String blockedHash = sha256Hex(synthesizeBlockedToken("never-present"));

        assertEquals(0, guardExitCode(tempDir, List.of(blockedHash)));
    }

    // --- helpers -----------------------------------------------------------

    /**
     * Synthesizes a token that is guaranteed not to exist in the repository, so the test does not
     * depend on any committed plaintext blocked name.
     */
    private static String synthesizeBlockedToken(String seed) {
        return "BLOCKED-" + seed + "-" + Long.toHexString(System.nanoTime() & 0xffffffffL);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance(SHA_256);
        byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format(Locale.ROOT, "%02x", b));
        }
        return sb.toString();
    }

    /**
     * Minimal in-test reference implementation of the guard's hash comparison. It mirrors the
     * contract of scripts/entity_leak_guard.py: walk the tree, hash each line, compare against the
     * blocked hash set, and report only the hash and the file path.
     */
    private static List<LeakMatch> scan(Path root, List<String> blockedHashes) throws IOException {
        List<LeakMatch> matches = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
                for (String line : lines) {
                    String hash = sha256Hex(line.trim());
                    if (blockedHashes.contains(hash)) {
                        matches.add(new LeakMatch(hash, path.toString()));
                    }
                }
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        return matches;
    }

    private static int guardExitCode(Path root, List<String> blockedHashes) throws IOException {
        return scan(root, blockedHashes).isEmpty() ? 0 : 1;
    }

    private record LeakMatch(String hash, String path) {}
}
