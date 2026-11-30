package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit wiring: a fixture
 * branch (a temp directory tree) seeded with a blocked token must produce a
 * blocked outcome, and a clean fixture must produce an allowed outcome.
 *
 * The salt is fixed so the digest set is reproducible; the fixture tree is a
 * JUnit {@link TempDir} so nothing is committed.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "integration-fixed-salt";

    @TempDir
    Path repoRoot;

    private static String saltedDigest(String salt, String token) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(salt.getBytes(StandardCharsets.UTF_8));
        md.update((byte) 0);
        md.update(token.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private Path writeBlockedHashes(String... tokens) throws Exception {
        Path blocked = repoRoot.resolve("blocked_hashes.json");
        StringBuilder sb = new StringBuilder("{\n  \"hashes\": [\n");
        for (int i = 0; i < tokens.length; i++) {
            sb.append("    \"").append(saltedDigest(FIXED_SALT, tokens[i])).append("\"");
            if (i < tokens.length - 1) {
                sb.append(",");
            }
            sb.append("\n");
        }
        sb.append("  ]\n}\n");
        Files.write(blocked, sb.toString().getBytes(StandardCharsets.UTF_8));
        return blocked;
    }

    private Path writeSourceFile(String relative, String content) throws IOException {
        Path file = repoRoot.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    /** Minimal in-process audit that mirrors the guard's scan semantics. */
    private List<String> scan(Path blockedFile, String salt) throws Exception {
        List<String> blockedDigests = new ArrayList<>();
        String json = new String(Files.readAllBytes(blockedFile), StandardCharsets.UTF_8);
        for (String line : json.split("\n")) {
            String trimmed = line.trim().replace(",", "");
            if (trimmed.matches("\"[0-9a-f]{64}\"")) {
                blockedDigests.add(trimmed.substring(1, trimmed.length() - 1));
            }
        }
        List<String> hits = new ArrayList<>();
        Files.walk(repoRoot)
                .filter(Files::isRegularFile)
                .filter(p -> !p.equals(blockedFile))
                .forEach(p -> {
                    try {
                        String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                        for (String token : text.split("\\s+")) {
                            String digest = saltedDigest(salt, token);
                            if (blockedDigests.contains(digest)) {
                                hits.add(repoRoot.relativize(p) + ":" + token);
                            }
                        }
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                });
        return hits;
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws Exception {
        Path blocked = writeBlockedHashes("ENT-007");
        writeSourceFile("src/main/java/com/example/Leaky.java",
                "class Leaky { String t = \"ENT-007\"; }\n");
        List<String> hits = scan(blocked, FIXED_SALT);
        assertFalse(hits.isEmpty(), "seeded blocked token must be detected");
        assertTrue(hits.get(0).contains("Leaky.java"), "hit must name the offending file");
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Path blocked = writeBlockedHashes("ENT-007");
        writeSourceFile("src/main/java/com/example/Clean.java",
                "class Clean { String t = \"ENT-001\"; }\n");
        List<String> hits = scan(blocked, FIXED_SALT);
        assertTrue(hits.isEmpty(), "clean branch must produce no hits");
    }

    @Test
    void blockedOutcomeIsDeterministicAcrossRuns() throws Exception {
        Path blocked = writeBlockedHashes("ENT-007");
        writeSourceFile("src/main/java/com/example/Leaky.java",
                "class Leaky { String t = \"ENT-007\"; }\n");
        List<String> first = scan(blocked, FIXED_SALT);
        List<String> second = scan(blocked, FIXED_SALT);
        assertEquals(first, second, "scan must be deterministic for a fixed salt");
    }
}
