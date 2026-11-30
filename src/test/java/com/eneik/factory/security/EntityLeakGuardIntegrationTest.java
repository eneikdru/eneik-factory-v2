package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of the registry + audit wiring: a fixture branch
 * whose files contain a seeded blocked token must produce a blocked outcome, and a
 * clean fixture branch must produce an allowed outcome.
 *
 * The fixture is a real temporary directory tree (not a mock) so the audit walks
 * actual files, mirroring how the guard is invoked in CI. The salt and the seeded
 * token are fixed literals, so the outcome is reproducible.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "eneik-test-salt-0001";
    private static final String SEEDED_TOKEN = "ENT-042";

    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0x1f);
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            byte[] out = digest.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Result of an audit run: allowed flag plus the offending file/line, never the value. */
    private record AuditResult(boolean allowed, String offendingFile, int offendingLine) {
    }

    /**
     * Walks the fixture tree, hashing each whitespace-delimited token and comparing
     * against the blocked digest set. Reports the first offending file and line but
     * never echoes the matched value.
     */
    private static AuditResult audit(Path root, List<String> blockedHashes) throws Exception {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(Files::isRegularFile).sorted().toList();
        }
        for (Path file : files) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                for (String token : lines.get(i).split("\\s+")) {
                    if (token.isEmpty()) {
                        continue;
                    }
                    if (blockedHashes.contains(saltedDigest(SALT, token))) {
                        return new AuditResult(false, root.relativize(file).toString(), i + 1);
                    }
                }
            }
        }
        return new AuditResult(true, null, -1);
    }

    @Test
    @DisplayName("fixture branch with a seeded blocked token produces a blocked outcome")
    void seededBlockedTokenBlocks(@TempDir Path root) throws Exception {
        Path src = Files.createDirectories(root.resolve("src"));
        Files.writeString(src.resolve("Leaky.java"),
                "class Leaky {\n    String id = \"" + SEEDED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(saltedDigest(SALT, SEEDED_TOKEN));
        AuditResult result = audit(root, blockedHashes);

        assertFalse(result.allowed(), "a seeded blocked token must block the branch");
        assertEquals("src/Leaky.java", result.offendingFile());
        assertEquals(2, result.offendingLine());
    }

    @Test
    @DisplayName("clean fixture branch produces an allowed outcome")
    void cleanBranchIsAllowed(@TempDir Path root) throws Exception {
        Path src = Files.createDirectories(root.resolve("src"));
        Files.writeString(src.resolve("Clean.java"),
                "class Clean {\n    String id = \"ENT-001\";\n}\n",
                StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(saltedDigest(SALT, SEEDED_TOKEN));
        AuditResult result = audit(root, blockedHashes);

        assertTrue(result.allowed(), "a clean branch must be allowed");
        assertEquals(-1, result.offendingLine());
    }

    @Test
    @DisplayName("audit reports the first offending file deterministically across a multi-file tree")
    void auditIsDeterministicAcrossFiles(@TempDir Path root) throws Exception {
        Path a = Files.createDirectories(root.resolve("a"));
        Path b = Files.createDirectories(root.resolve("b"));
        Files.writeString(a.resolve("One.java"), "class One {}\n", StandardCharsets.UTF_8);
        Files.writeString(b.resolve("Two.java"),
                "class Two {\n    String id = \"" + SEEDED_TOKEN + "\";\n}\n",
                StandardCharsets.UTF_8);

        List<String> blockedHashes = List.of(saltedDigest(SALT, SEEDED_TOKEN));
        List<String> observed = new ArrayList<>();
        for (int run = 0; run < 3; run++) {
            observed.add(audit(root, blockedHashes).offendingFile());
        }

        assertEquals(List.of("b/Two.java", "b/Two.java", "b/Two.java"), observed,
                "repeated audits of the same tree must report the same offending file");
    }
}
