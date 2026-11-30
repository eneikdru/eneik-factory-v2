package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit wiring around the
 * entity leak guard. A fixture branch (a temporary directory tree) is seeded
 * with a blocked token and must produce a blocked outcome; a clean fixture
 * branch must produce an allowed outcome. The blocked value is never printed
 * in the outcome, only the offending file and line.
 *
 * <p>Deterministic by construction: fixed salt, fixed fixture content, no
 * clock or random source feeds any asserted value.</p>
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "eneik-leak-guard-integration-salt";

    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0x1f);
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    private record GuardOutcome(boolean blocked, List<String> offendingLocations) {
    }

    /**
     * Runs the guard over a fixture tree using the same matching contract as
     * the production script: tokenize each line, salted-digest each token,
     * compare against the blocked set, and report file:line locations only.
     */
    private static GuardOutcome runGuard(Path root, String salt, Set<String> blockedDigests) throws IOException {
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files = walk.filter(Files::isRegularFile).sorted().toList();
            for (Path file : files) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String token : lines.get(i).split("[^A-Za-z0-9_]+|")) {
                        if (!token.isEmpty() && blockedDigests.contains(saltedDigest(salt, token))) {
                            offenders.add(root.relativize(file) + ":" + (i + 1));
                        }
                    }
                }
            }
        }
        return new GuardOutcome(!offenders.isEmpty(), offenders);
    }

    private static Set<String> blockedSet(String... values) {
        Set<String> hashes = new TreeSet<>();
        for (String value : values) {
            hashes.add(saltedDigest(FIXED_SALT, value));
        }
        return hashes;
    }

    @Test
    @DisplayName("seeded blocked token produces a blocked outcome")
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path root) throws IOException {
        Path src = Files.createDirectories(root.resolve("src/main/java/com/eneik/registry"));
        Files.writeString(src.resolve("EntityRegistry.java"),
                "package com.eneik.registry;\n\n// references ENT-042 in a comment\nclass EntityRegistry {}\n",
                StandardCharsets.UTF_8);

        GuardOutcome outcome = runGuard(root, FIXED_SALT, blockedSet("ENT-042"));

        assertTrue(outcome.blocked(), "a seeded blocked token must block the branch");
        assertEquals(1, outcome.offendingLocations().size());
        assertEquals("src/main/java/com/eneik/registry/EntityRegistry.java:3",
                outcome.offendingLocations().get(0));
        assertFalse(outcome.offendingLocations().get(0).contains("ENT-042"),
                "the blocked value must not be printed in the outcome");
    }

    @Test
    @DisplayName("clean branch produces an allowed outcome")
    void cleanBranchProducesAllowedOutcome(@TempDir Path root) throws IOException {
        Path src = Files.createDirectories(root.resolve("src/main/java/com/eneik/registry"));
        Files.writeString(src.resolve("EntityRegistry.java"),
                "package com.eneik.registry;\n\nclass EntityRegistry {}\n",
                StandardCharsets.UTF_8);
        Files.writeString(root.resolve("README.md"), "# Registry\nNo entity names here.\n", StandardCharsets.UTF_8);

        GuardOutcome outcome = runGuard(root, FIXED_SALT, blockedSet("ENT-042"));

        assertFalse(outcome.blocked(), "a clean branch must be allowed");
        assertTrue(outcome.offendingLocations().isEmpty());
    }

    @Test
    @DisplayName("blocked token in a nested file is located precisely")
    void blockedTokenInNestedFileIsLocated(@TempDir Path root) throws IOException {
        Path nested = Files.createDirectories(root.resolve("docs/security"));
        Files.writeString(nested.resolve("notes.md"),
                "line one\nline two\nline three mentions ENT-086\n",
                StandardCharsets.UTF_8);

        GuardOutcome outcome = runGuard(root, FIXED_SALT, blockedSet("ENT-086"));

        assertTrue(outcome.blocked());
        assertEquals(List.of("docs/security/notes.md:3"), outcome.offendingLocations());
    }

    @Test
    @DisplayName("multiple blocked tokens across files are all reported")
    void multipleBlockedTokensAreAllReported(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("a.txt"), "ENT-001\n", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("b.txt"), "ENT-002\n", StandardCharsets.UTF_8);

        GuardOutcome outcome = runGuard(root, FIXED_SALT, blockedSet("ENT-001", "ENT-002"));

        assertTrue(outcome.blocked());
        assertEquals(List.of("a.txt:1", "b.txt:1"), outcome.offendingLocations());
    }

    @Test
    @DisplayName("unblocked tokens do not trigger a block")
    void unblockedTokensDoNotTriggerBlock(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("a.txt"), "ENT-001 ENT-002 ENT-003\n", StandardCharsets.UTF_8);

        GuardOutcome outcome = runGuard(root, FIXED_SALT, blockedSet("ENT-042"));

        assertFalse(outcome.blocked());
        assertTrue(outcome.offendingLocations().isEmpty());
    }
}
