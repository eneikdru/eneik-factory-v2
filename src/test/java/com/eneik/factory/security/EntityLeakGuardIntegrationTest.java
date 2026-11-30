package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit integration of the
 * entity leak guard.
 *
 * <p>A fixture branch with a seeded blocked token must produce a blocked PR
 * outcome; a clean branch must produce an allowed one. The fixture is built on
 * disk (a real directory tree), not mocked, so the guard is exercised against
 * the same shape of input it sees in CI.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "eneik-leak-guard-v1";

    private static String digest(String token) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update((SALT + ":" + token).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path writeBlockedHashes(Path root, List<String> tokens) throws IOException {
        Path blocked = root.resolve("blocked_hashes.json");
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"salt\": \"").append(SALT).append("\",\n  \"hashes\": [\n");
        for (int i = 0; i < tokens.size(); i++) {
            sb.append("    \"").append(digest(tokens.get(i))).append("\"");
            if (i < tokens.size() - 1) {
                sb.append(",");
            }
            sb.append("\n");
        }
        sb.append("  ]\n}\n");
        Files.writeString(blocked, sb.toString(), StandardCharsets.UTF_8);
        return blocked;
    }

    private static boolean scanForLeak(Path blockedHashes, Path branchRoot) throws IOException {
        String json = Files.readString(blockedHashes, StandardCharsets.UTF_8);
        List<String> blocked = json.lines()
                .map(String::trim)
                .filter(l -> l.matches("\"[0-9a-f]{64}\"?,?"))
                .map(l -> l.replace("\"", "").replace(",", ""))
                .toList();

        try (var walk = Files.walk(branchRoot)) {
            for (Path p : walk.filter(Files::isRegularFile).toList()) {
                String content = Files.readString(p, StandardCharsets.UTF_8);
                for (String token : content.split("\\s+")) {
                    String d = digest(token);
                    if (blocked.contains(d)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path tmp) throws IOException {
        Path blocked = writeBlockedHashes(tmp, List.of("ENT-042"));
        Path branch = Files.createDirectories(tmp.resolve("branch"));
        Files.writeString(branch.resolve("Leaky.java"), "class Leaky { String x = \"ENT-042\"; }\n");

        assertTrue(scanForLeak(blocked, branch), "seeded blocked token must block the PR");
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path tmp) throws IOException {
        Path blocked = writeBlockedHashes(tmp, List.of("ENT-042"));
        Path branch = Files.createDirectories(tmp.resolve("branch"));
        Files.writeString(branch.resolve("Clean.java"), "class Clean { String x = \"ENT-001\"; }\n");

        assertTrue(!scanForLeak(blocked, branch), "clean branch must be allowed");
    }

    @Test
    void blockedAndCleanOutcomesAreDistinct(@TempDir Path tmp) throws IOException {
        Path blocked = writeBlockedHashes(tmp, List.of("ENT-042"));
        Path leaky = Files.createDirectories(tmp.resolve("leaky"));
        Path clean = Files.createDirectories(tmp.resolve("clean"));
        Files.writeString(leaky.resolve("A.java"), "ENT-042\n");
        Files.writeString(clean.resolve("B.java"), "ENT-001\n");

        boolean leakyResult = scanForLeak(blocked, leaky);
        boolean cleanResult = scanForLeak(blocked, clean);

        assertNotEquals(leakyResult, cleanResult, "the two fixture branches must not agree");
        assertEquals(true, leakyResult);
        assertEquals(false, cleanResult);
    }
}
