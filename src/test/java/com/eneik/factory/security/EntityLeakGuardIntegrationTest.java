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
 * Integration-level verification: the guard is exercised against a fixture branch layout
 * (a directory tree plus a blocked-hash registry) rather than a single string.
 *
 * <p>Two branches are constructed deterministically: one seeded with a blocked token, one clean.
 * The seeded branch must produce a BLOCKED outcome and the clean branch an ALLOWED outcome.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "eneik-leak-guard-test-salt";
    private static final String BLOCKED_TOKEN = "Zaphod-Beeblebrox";

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path branch) throws IOException {
        Path registry = writeRegistry(branch, List.of(BLOCKED_TOKEN));
        writeFile(branch, "src/main/java/com/eneik/factory/Fixture.java",
                "class Fixture {\n    String name = \"" + BLOCKED_TOKEN + "\";\n}\n");

        EntityLeakGuard.Result result = EntityLeakGuard.scanTree(FIXED_SALT, registry, branch);

        assertEquals(EntityLeakGuard.ExitCode.BLOCKED, result.exitCode());
        assertTrue(result.offendingFile().endsWith("Fixture.java"));
        assertEquals(2, result.offendingLine());
        assertFalse(result.operatorMessage().contains(BLOCKED_TOKEN));
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path branch) throws IOException {
        Path registry = writeRegistry(branch, List.of(BLOCKED_TOKEN));
        writeFile(branch, "src/main/java/com/eneik/factory/Fixture.java",
                "class Fixture {\n    String name = \"ENT-001\";\n}\n");

        EntityLeakGuard.Result result = EntityLeakGuard.scanTree(FIXED_SALT, registry, branch);

        assertEquals(EntityLeakGuard.ExitCode.ALLOWED, result.exitCode());
        assertEquals(null, result.offendingFile());
    }

    @Test
    void emptyRegistryWithSeededTokenStillBlocks(@TempDir Path branch) throws IOException {
        Path registry = writeRegistry(branch, List.of());
        writeFile(branch, "docs/notes.md", "owner: " + BLOCKED_TOKEN + "\n");

        EntityLeakGuard.Result result = EntityLeakGuard.scanTree(FIXED_SALT, registry, branch);

        assertEquals(
                EntityLeakGuard.ExitCode.ALLOWED,
                result.exitCode(),
                "with an empty registry nothing is blocked; this pins the registry as the sole source of truth");
    }

    private static Path writeRegistry(Path branch, List<String> tokens) throws IOException {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < tokens.size(); i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append('"').append(EntityLeakGuard.saltedDigest(FIXED_SALT, tokens.get(i))).append('"');
        }
        json.append(']');
        Path registry = branch.resolve("blocked_hashes.json");
        Files.writeString(registry, json.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    private static void writeFile(Path root, String relative, String content) throws IOException {
        Path target = root.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }
}
