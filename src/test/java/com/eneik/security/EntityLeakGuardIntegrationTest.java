package com.eneik.security;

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
 * Integration coverage for the registry + audit wiring of the leak guard.
 *
 * <p>A fixture branch with a seeded blocked token must produce a blocked outcome; a clean
 * branch must produce an allowed outcome. The fixture is built on disk in a temp directory so
 * the test exercises the real file-reading path, not a mock.
 */
class EntityLeakGuardIntegrationTest {

    private static final String SALT = "integration-salt";

    @TempDir
    Path workDir;

    private Path writeBlocklist(String... tokens) throws IOException {
        Path file = workDir.resolve("blocked_hashes.json");
        StringBuilder sb = new StringBuilder("{\n  \"salt\": \"" + SALT + "\",\n  \"hashes\": [\n");
        for (int i = 0; i < tokens.length; i++) {
            sb.append("    \"").append(EntityLeakGuard.saltedDigest(SALT, tokens[i])).append("\"");
            if (i < tokens.length - 1) {
                sb.append(',');
            }
            sb.append('\n');
        }
        sb.append("  ]\n}\n");
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return file;
    }

    private Path writeSource(String name, String content) throws IOException {
        Path file = workDir.resolve(name);
        Files.createDirectories(file.getParent() == null ? workDir : file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws IOException {
        Path blocklist = writeBlocklist("ENT-042");
        Path source = writeSource("src/Leaky.java", "class Leaky { String x = \"ENT-042\"; }\n");

        EntityLeakGuard.Result result = EntityLeakGuard.scan(blocklist, List.of(source));

        assertEquals(EntityLeakGuard.Verdict.LEAK, result.verdict());
        assertFalse(result.findings().isEmpty(), "a leak must produce at least one finding");
        assertEquals(source, result.findings().get(0).file());
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws IOException {
        Path blocklist = writeBlocklist("ENT-042");
        Path source = writeSource("src/Clean.java", "class Clean { String x = \"ENT-007\"; }\n");

        EntityLeakGuard.Result result = EntityLeakGuard.scan(blocklist, List.of(source));

        assertEquals(EntityLeakGuard.Verdict.CLEAN, result.verdict());
        assertTrue(result.findings().isEmpty());
    }

    @Test
    void findingReportsFileAndLineButNotTheBlockedValue() throws IOException {
        Path blocklist = writeBlocklist("ENT-042");
        Path source = writeSource("src/Leaky.java",
                "line one\nline two\nclass Leaky { String x = \"ENT-042\"; }\n");

        EntityLeakGuard.Result result = EntityLeakGuard.scan(blocklist, List.of(source));

        EntityLeakGuard.Finding finding = result.findings().get(0);
        assertEquals(source, finding.file());
        assertEquals(3, finding.line());
        assertFalse(finding.toString().contains("ENT-042"),
                "the blocked value must never appear in the finding");
    }

    @Test
    void missingBlocklistIsConfigErrorNotSilentPass() throws IOException {
        Path missing = workDir.resolve("does-not-exist.json");
        Path source = writeSource("src/Clean.java", "class Clean {}\n");

        EntityLeakGuard.Result result = EntityLeakGuard.scan(missing, List.of(source));

        assertEquals(EntityLeakGuard.Verdict.CONFIG_ERROR, result.verdict());
    }
}
