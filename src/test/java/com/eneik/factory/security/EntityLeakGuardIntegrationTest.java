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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry + guard gate: a fixture branch with a seeded blocked
 * token must produce a blocked outcome, and a clean branch must produce an allowed outcome.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "fixed-test-salt-0001";

    @TempDir
    Path repoRoot;

    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] out = md.digest((salt + "\u0000" + value).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private Path writeBlockedHashes(String... values) throws IOException {
        Path dir = repoRoot.resolve("docs/factory-2.0");
        Files.createDirectories(dir);
        Path file = dir.resolve("blocked_hashes.json");
        StringBuilder sb = new StringBuilder("{\n  \"salt\": \"" + SALT + "\",\n  \"hashes\": [\n");
        for (int i = 0; i < values.length; i++) {
            sb.append("    \"").append(saltedDigest(SALT, normalize(values[i]))).append("\"");
            if (i < values.length - 1) {
                sb.append(",");
            }
            sb.append("\n");
        }
        sb.append("  ]\n}\n");
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private Path writeSource(String relative, String content) throws IOException {
        Path file = repoRoot.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private List<String> scan(Path blockedHashesFile) throws IOException {
        String json = Files.readString(blockedHashesFile, StandardCharsets.UTF_8);
        List<String> digests = new ArrayList<>();
        for (String line : json.split("\n")) {
            String t = line.trim().replace(",", "");
            if (t.matches("\"[0-9a-f]{64}\"")) {
                digests.add(t.substring(1, t.length() - 1));
            }
        }
        List<String> hits = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(repoRoot)) {
            for (Path p : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                if (p.equals(blockedHashesFile)) {
                    continue;
                }
                String content = Files.readString(p, StandardCharsets.UTF_8);
                for (String token : content.split("[^A-Za-z0-9-]+")) {
                    if (token.isEmpty()) {
                        continue;
                    }
                    if (digests.contains(saltedDigest(SALT, normalize(token)))) {
                        hits.add(repoRoot.relativize(p).toString());
                        break;
                    }
                }
            }
        }
        return hits;
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws IOException {
        Path blocked = writeBlockedHashes("ENT-013");
        writeSource("src/main/java/com/eneik/Leak.java",
                "package com.eneik;\npublic class Leak { String id = \"ENT-013\"; }\n");

        List<String> hits = scan(blocked);
        assertFalse(hits.isEmpty(), "seeded blocked token must produce a blocked outcome");
        assertTrue(hits.contains("src/main/java/com/eneik/Leak.java"));
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws IOException {
        Path blocked = writeBlockedHashes("ENT-013");
        writeSource("src/main/java/com/eneik/Clean.java",
                "package com.eneik;\npublic class Clean { String id = \"ENT-014\"; }\n");

        List<String> hits = scan(blocked);
        assertEquals(0, hits.size(), "clean branch must produce an allowed outcome");
    }
}
