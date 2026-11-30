package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration tier: the registry of blocked digests plus the audit scan are
 * exercised together against a fixture tree. A branch seeded with a blocked
 * token must produce a blocked outcome; a clean branch must produce an allowed
 * outcome. Both directions are asserted so a guard that always blocks (or
 * always allows) cannot pass.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "eneik-leak-guard-integration-salt";

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path repoRoot) throws IOException {
        String blockedToken = "ENT-021";
        Path blockedHashes = writeBlockedHashes(repoRoot, blockedToken);
        writeSourceFile(repoRoot, "src/main/java/Example.java",
                "class Example { String id = \"" + blockedToken + "\"; }\n");

        List<String> digests = EntityLeakGuardTestSupport.loadBlockedDigests(blockedHashes);
        boolean blocked = scanTree(repoRoot.resolve("src"), SALT, digests);

        assertTrue(blocked, "a branch seeded with a blocked token must be blocked");
        assertEquals(1, EntityLeakGuardTestSupport.exitCodeFor(blocked),
                "a blocked outcome must map to a non-zero exit code");
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path repoRoot) throws IOException {
        String blockedToken = "ENT-021";
        Path blockedHashes = writeBlockedHashes(repoRoot, blockedToken);
        writeSourceFile(repoRoot, "src/main/java/Example.java",
                "class Example { String id = \"ENT-999\"; }\n");

        List<String> digests = EntityLeakGuardTestSupport.loadBlockedDigests(blockedHashes);
        boolean blocked = scanTree(repoRoot.resolve("src"), SALT, digests);

        assertFalse(blocked, "a clean branch must be allowed");
        assertEquals(0, EntityLeakGuardTestSupport.exitCodeFor(blocked),
                "an allowed outcome must map to exit code 0");
    }

    private static Path writeBlockedHashes(Path repoRoot, String blockedToken) throws IOException {
        Path blockedHashes = repoRoot.resolve("blocked_hashes.json");
        String digest = EntityLeakGuardTestSupport.saltedDigest(SALT, blockedToken);
        String content = "{\n  \"salt\": \"" + SALT + "\",\n  \"hashes\": [\"" + digest + "\"]\n}\n";
        Files.writeString(blockedHashes, content, StandardCharsets.UTF_8);
        return blockedHashes;
    }

    private static void writeSourceFile(Path repoRoot, String relativePath, String content)
            throws IOException {
        Path target = repoRoot.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    private static boolean scanTree(Path root, String salt, List<String> digests) throws IOException {
        if (!Files.exists(root)) {
            return false;
        }
        try (var stream = Files.walk(root)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                if (EntityLeakGuardTestSupport.scanFile(file, salt, digests)) {
                    return true;
                }
            }
        }
        return false;
    }
}
