package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit wiring: a fixture branch
 * with a seeded blocked token must produce a blocked outcome, and a clean branch
 * must produce an allowed one.
 *
 * <p>The fixture is a real temporary directory laid out like a branch checkout, so
 * the test exercises the same file-reading path the guard uses in production rather
 * than a mock. The salt and token are fixed constants, so the outcome is deterministic.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "eneik-test-salt-0001";
    private static final String BLOCKED_TOKEN = "zz-blocked-token-fixture";
    private static final String CLEAN_TOKEN = "zz-clean-token-fixture";

    @Test
    @DisplayName("a fixture branch with a seeded blocked token produces a blocked outcome")
    void seededBlockedTokenBlocksTheBranch(@TempDir Path branchRoot) throws IOException {
        Path blockedHashes = branchRoot.resolve("blocked_hashes.txt");
        Files.writeString(blockedHashes,
                "# blocked entity digests\n"
                        + LeakGuardLogic.saltedDigest(BLOCKED_TOKEN, FIXED_SALT) + "\n",
                StandardCharsets.UTF_8);

        Path sourceFile = branchRoot.resolve("Seeded.java");
        Files.writeString(sourceFile,
                "class Seeded {\n"
                        + "    static final String NAME = \"" + BLOCKED_TOKEN + "\";\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        List<String> blocked = LeakGuardLogic.parseBlockedHashes(Files.readAllLines(blockedHashes));
        assertEquals(1, blocked.size(), "the fixture must contain exactly one well-formed blocked digest");

        boolean leaked = scanFile(sourceFile, blocked);
        assertTrue(leaked, "a branch containing the seeded blocked token must be blocked");
        assertEquals(1, LeakGuardLogic.exitCodeFor(leaked, false),
                "a blocked branch must map to a non-zero exit code");
    }

    @Test
    @DisplayName("a clean fixture branch produces an allowed outcome")
    void cleanBranchIsAllowed(@TempDir Path branchRoot) throws IOException {
        Path blockedHashes = branchRoot.resolve("blocked_hashes.txt");
        Files.writeString(blockedHashes,
                "# blocked entity digests\n"
                        + LeakGuardLogic.saltedDigest(BLOCKED_TOKEN, FIXED_SALT) + "\n",
                StandardCharsets.UTF_8);

        Path sourceFile = branchRoot.resolve("Clean.java");
        Files.writeString(sourceFile,
                "class Clean {\n"
                        + "    static final String NAME = \"" + CLEAN_TOKEN + "\";\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        List<String> blocked = LeakGuardLogic.parseBlockedHashes(Files.readAllLines(blockedHashes));
        boolean leaked = scanFile(sourceFile, blocked);

        assertFalse(leaked, "a branch without the blocked token must be allowed");
        assertEquals(0, LeakGuardLogic.exitCodeFor(leaked, false),
                "an allowed branch must map to exit code 0");
    }

    @Test
    @DisplayName("a malformed blocked-hash file does not block a clean branch")
    void malformedBlockedHashFileDoesNotBlock(@TempDir Path branchRoot) throws IOException {
        Path blockedHashes = branchRoot.resolve("blocked_hashes.txt");
        Files.writeString(blockedHashes, "not-a-digest\n# comment\n", StandardCharsets.UTF_8);

        Path sourceFile = branchRoot.resolve("Clean.java");
        Files.writeString(sourceFile, "class Clean {}\n", StandardCharsets.UTF_8);

        List<String> blocked = LeakGuardLogic.parseBlockedHashes(Files.readAllLines(blockedHashes));
        assertTrue(blocked.isEmpty(), "malformed lines must be dropped during parsing");
        assertFalse(scanFile(sourceFile, blocked), "an empty blocked set must not block a clean branch");
    }

    private static boolean scanFile(Path file, List<String> blockedHashes) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (String line : lines) {
            if (LeakGuardLogic.scanLine(line, FIXED_SALT, blockedHashes).leaked()) {
                return true;
            }
        }
        return false;
    }
}
