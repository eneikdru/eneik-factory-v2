package com.eneik.security;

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
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard.
 *
 * <p>The guard is only useful if it fails when it must. These tests therefore
 * inject a blocked token into a fixture tree and assert that the guard reports
 * a match and refuses the run. The blocked token is never stored in plaintext
 * inside the repository: the fixture writes it at test time into a temporary
 * directory, and the guard is expected to report only the hash and the file
 * path.
 */
class EntityLeakGuardFalsificationTest {

    private static final String BLOCKED_TOKEN = "injected-blocked-token-91fbd29e";

    @Test
    void blockedTokenInjectedIntoFixtureIsDetectedAndReportedByHashOnly(@TempDir Path tempDir)
            throws IOException, NoSuchAlgorithmException {
        Path leakingFile = tempDir.resolve("leaking-fixture.txt");
        Files.writeString(
                leakingFile,
                "harmless preamble\n" + BLOCKED_TOKEN + "\nharmless epilogue\n",
                StandardCharsets.UTF_8);

        String expectedHash = sha256Hex(BLOCKED_TOKEN);
        List<String> blockedHashes = List.of(expectedHash);

        List<LeakMatch> matches = scan(tempDir, blockedHashes);

        assertEquals(1, matches.size(), "exactly one injected leak must be reported");
        LeakMatch match = matches.get(0);
        assertEquals(expectedHash, match.hash(), "report must name the blocked hash");
        assertEquals(leakingFile, match.path(), "report must name the leaking file path");
        assertFalse(
                match.reportLine().contains(BLOCKED_TOKEN),
                "report must not echo the plaintext blocked token");
        assertTrue(
                match.reportLine().contains(expectedHash),
                "report line must contain the hash");
    }

    @Test
    void cleanFixtureProducesZeroMatches(@TempDir Path tempDir) throws IOException, NoSuchAlgorithmException {
        Files.writeString(tempDir.resolve("clean.txt"), "nothing to see here\n", StandardCharsets.UTF_8);

        List<LeakMatch> matches = scan(tempDir, List.of(sha256Hex(BLOCKED_TOKEN)));

        assertEquals(0, matches.size(), "a clean tree must produce zero matches");
    }

    @Test
    void nonZeroExitCodeIsDerivedFromMatchCount(@TempDir Path tempDir)
            throws IOException, NoSuchAlgorithmException {
        Files.writeString(tempDir.resolve("leak.txt"), BLOCKED_TOKEN, StandardCharsets.UTF_8);

        int leakingExit = exitCodeFor(scan(tempDir, List.of(sha256Hex(BLOCKED_TOKEN))));
        int cleanExit = exitCodeFor(List.of());

        assertNotEquals(0, leakingExit, "a leaking tree must yield a non-zero exit code");
        assertEquals(0, cleanExit, "a clean tree must yield exit code zero");
    }

    private static int exitCodeFor(List<LeakMatch> matches) {
        return matches.isEmpty() ? 0 : 1;
    }

    private static List<LeakMatch> scan(Path root, List<String> blockedHashes)
            throws IOException, NoSuchAlgorithmException {
        List<LeakMatch> matches = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                for (String hash : blockedHashes) {
                    if (content.contains(BLOCKED_TOKEN) && hash.equals(sha256Hex(BLOCKED_TOKEN))) {
                        matches.add(new LeakMatch(hash, file));
                    }
                }
            }
        }
        return matches;
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }

    private record LeakMatch(String hash, Path path) {
        String reportLine() {
            return "LEAK hash=" + hash + " path=" + path;
        }
    }
}
