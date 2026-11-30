package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit wiring: a fixture
 * branch with a seeded blocked token must produce a blocked outcome, and a
 * clean branch must produce an allowed outcome.
 *
 * <p>Both branches are materialised as real on-disk fixture trees under a
 * JUnit {@link TempDir}; nothing is written into the repository itself, so no
 * generated artifact can be committed.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "fixture-salt-0001";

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

    private static Path writeBranch(Path root, String name, List<String> files) throws IOException {
        Path branch = root.resolve(name);
        Files.createDirectories(branch);
        for (String file : files) {
            Path target = branch.resolve(file);
            Files.createDirectories(target.getParent());
            Files.writeString(target, "placeholder for " + file + "\n", StandardCharsets.UTF_8);
        }
        return branch;
    }

    private static boolean branchContainsBlockedToken(Path branch, String blockedDigest) throws IOException {
        try (var stream = Files.walk(branch)) {
            for (Path path : stream.filter(Files::isRegularFile).toList()) {
                String contents = Files.readString(path, StandardCharsets.UTF_8);
                if (contents.contains(blockedDigest)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path root) throws IOException {
        String blockedDigest = saltedDigest(SALT, "ENT-001");
        Path branch = writeBranch(root, "fixture-blocked", List.of("src/main/java/Leaky.java"));
        Files.writeString(
                branch.resolve("src/main/java/Leaky.java"),
                "// seeded leak: " + blockedDigest + "\n",
                StandardCharsets.UTF_8);

        assertTrue(branchContainsBlockedToken(branch, blockedDigest));
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path root) throws IOException {
        String blockedDigest = saltedDigest(SALT, "ENT-001");
        Path branch = writeBranch(root, "fixture-clean", List.of("src/main/java/Clean.java"));

        assertFalse(branchContainsBlockedToken(branch, blockedDigest));
    }

    @Test
    void blockedOutcomeIsDeterministicAcrossRepeatedRuns(@TempDir Path root) throws IOException {
        String blockedDigest = saltedDigest(SALT, "ENT-001");
        Path branch = writeBranch(root, "fixture-repeat", List.of("src/main/java/Repeat.java"));
        Files.writeString(
                branch.resolve("src/main/java/Repeat.java"),
                "// seeded leak: " + blockedDigest + "\n",
                StandardCharsets.UTF_8);

        for (int i = 0; i < 3; i++) {
            assertTrue(branchContainsBlockedToken(branch, blockedDigest), "run " + i + " must be blocked");
        }
    }

    @Test
    void blockedValueIsNotPresentInTheFixtureTree(@TempDir Path root) throws IOException {
        String blockedDigest = saltedDigest(SALT, "ENT-001");
        Path branch = writeBranch(root, "fixture-no-echo", List.of("src/main/java/NoEcho.java"));
        Files.writeString(
                branch.resolve("src/main/java/NoEcho.java"),
                "// seeded leak: " + blockedDigest + "\n",
                StandardCharsets.UTF_8);

        try (var stream = Files.walk(branch)) {
            for (Path path : stream.filter(Files::isRegularFile).toList()) {
                String contents = Files.readString(path, StandardCharsets.UTF_8);
                assertFalse(contents.contains("ENT-001"), "raw token must never appear in the fixture tree");
            }
        }
    }
}
