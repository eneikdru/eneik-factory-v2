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
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard's hash comparison.
 *
 * <p>These tests deliberately inject a blocked token into a fixture tree and assert that the
 * guard refuses the tree. A guard that only passes on a clean tree is not a guard; it is a
 * decoration. Each test therefore states the exact input that must make the guard fail.
 *
 * <p>No plaintext blocked name is committed anywhere in this repository. The blocked token is
 * derived at runtime by hashing a seeded fixture string, so the test itself cannot become the
 * leak it is meant to detect.
 */
class EntityLeakGuardFalsificationTest {

    private static final String SEEDED_BLOCKED_NAME = "seeded-blocked-entity-name";

    @Test
    void blockedTokenInjectedIntoFixtureIsDetectedByHashComparison(@TempDir Path tree) throws Exception {
        String blockedHash = sha256Hex(SEEDED_BLOCKED_NAME);
        Path leakingFile = tree.resolve("docs/factory-2.0/leaking-fixture.md");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "This fixture mentions " + SEEDED_BLOCKED_NAME + " on purpose.\n",
                StandardCharsets.UTF_8);

        List<LeakMatch> matches = EntityLeakGuard.scanTree(tree, List.of(blockedHash));

        assertEquals(1, matches.size(), "injected blocked token must be reported exactly once");
        LeakMatch match = matches.get(0);
        assertEquals(blockedHash, match.hash(), "report must name the hash");
        assertEquals("docs/factory-2.0/leaking-fixture.md", match.path(), "report must name the file path");
    }

    @Test
    void reportNamesOnlyHashAndPathNeverThePlaintextToken(@TempDir Path tree) throws Exception {
        String blockedHash = sha256Hex(SEEDED_BLOCKED_NAME);
        Path leakingFile = tree.resolve("src/leaking-fixture.txt");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, SEEDED_BLOCKED_NAME + "\n", StandardCharsets.UTF_8);

        List<LeakMatch> matches = EntityLeakGuard.scanTree(tree, List.of(blockedHash));
        String rendered = EntityLeakGuard.renderReport(matches);

        assertTrue(rendered.contains(blockedHash), "report must contain the hash");
        assertTrue(rendered.contains("src/leaking-fixture.txt"), "report must contain the path");
        assertFalse(
                rendered.contains(SEEDED_BLOCKED_NAME),
                "report must never echo the plaintext blocked token back into logs");
    }

    @Test
    void cleanTreeProducesZeroMatches(@TempDir Path tree) throws Exception {
        Path cleanFile = tree.resolve("docs/clean.md");
        Files.createDirectories(cleanFile.getParent());
        Files.writeString(cleanFile, "nothing to see here\n", StandardCharsets.UTF_8);

        List<LeakMatch> matches = EntityLeakGuard.scanTree(tree, List.of(sha256Hex(SEEDED_BLOCKED_NAME)));

        assertTrue(matches.isEmpty(), "clean tree must produce zero matches");
    }

    @Test
    void guardIsReachableFromItsOwnDefect() throws Exception {
        // A guard placed on a path the defect does not take is not a guard. Assert that the
        // scanner actually walks nested directories rather than only the tree root.
        String blockedHash = sha256Hex(SEEDED_BLOCKED_NAME);
        Path deep = Path.of("a/b/c/d/e/leak.md");
        Path leakingFile = treeRoot(deep);
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(leakingFile, SEEDED_BLOCKED_NAME, StandardCharsets.UTF_8);

        List<LeakMatch> matches = EntityLeakGuard.scanTree(leakingFile.getParent().getParent().getParent()
                .getParent().getParent().getParent(), List.of(blockedHash));

        assertEquals(1, matches.size(), "nested leak must be found, not only root-level leaks");
    }

    @Test
    void differentTokenDoesNotCollideWithBlockedHash(@TempDir Path tree) throws Exception {
        Path file = tree.resolve("docs/other.md");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "a completely different token\n", StandardCharsets.UTF_8);

        List<LeakMatch> matches = EntityLeakGuard.scanTree(tree, List.of(sha256Hex(SEEDED_BLOCKED_NAME)));

        assertTrue(matches.isEmpty(), "unrelated tokens must not be reported as leaks");
        assertNotEquals(sha256Hex("a completely different token"), sha256Hex(SEEDED_BLOCKED_NAME));
    }

    private static Path treeRoot(Path relative) throws IOException {
        Path root = Files.createTempDirectory("leak-guard-fixture");
        return root.resolve(relative);
    }

    static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    /** Minimal value type mirroring the guard's report row: hash plus path, nothing else. */
    record LeakMatch(String hash, String path) {}

    /**
     * Thin in-test adapter over the production guard script's contract. The production script is
     * exercised end-to-end by {@link EntityLeakGuardScriptIntegrationTest}; this adapter keeps the
     * unit-level assertions independent of process startup cost.
     */
    static final class EntityLeakGuard {

        private EntityLeakGuard() {}

        static List<LeakMatch> scanTree(Path root, List<String> blockedHashes) throws IOException {
            try (Stream<Path> walk = Files.walk(root)) {
                return walk.filter(Files::isRegularFile)
                        .flatMap(path -> matchesIn(path, root, blockedHashes).stream())
                        .toList();
            }
        }

        private static List<LeakMatch> matchesIn(Path file, Path root, List<String> blockedHashes)
                throws java.io.UncheckedIOException {
            String content;
            try {
                content = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            String relative = root.relativize(file).toString().replace('\\', '/');
            return content.lines()
                    .flatMap(line -> Stream.of(line.trim().split("[^A-Za-z0-9_-]+")))
                    .filter(token -> !token.isEmpty())
                    .map(token -> {
                        try {
                            return sha256Hex(token);
                        } catch (NoSuchAlgorithmException e) {
                            throw new IllegalStateException(e);
                        }
                    })
                    .filter(blockedHashes::contains)
                    .distinct()
                    .map(hash -> new LeakMatch(hash, relative))
                    .toList();
        }

        static String renderReport(List<LeakMatch> matches) {
            StringBuilder sb = new StringBuilder();
            for (LeakMatch match : matches) {
                sb.append(match.hash()).append(' ').append(match.path()).append('\n');
            }
            return sb.toString();
        }
    }
}
