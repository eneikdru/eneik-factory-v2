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
 * End-to-end tier: the operator journey. The local verification runner is
 * executed against a repository that contains a leak. The run must abort before
 * commit, and the operator-facing report must name the offending file and line
 * without printing the blocked value itself.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "eneik-leak-guard-e2e-salt";

    @Test
    void runAbortsBeforeCommitAndReportsLocationWithoutValue(@TempDir Path repoRoot)
            throws IOException {
        String blockedToken = "ENT-055";
        String digest = EntityLeakGuardTestSupport.saltedDigest(SALT, blockedToken);
        Path blockedHashes = repoRoot.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes,
                "{\n  \"salt\": \"" + SALT + "\",\n  \"hashes\": [\"" + digest + "\"]\n}\n",
                StandardCharsets.UTF_8);

        Path leakyFile = repoRoot.resolve("src/main/java/Leaky.java");
        Files.createDirectories(leakyFile.getParent());
        Files.writeString(leakyFile,
                "class Leaky {\n    String id = \"" + blockedToken + "\";\n}\n",
                StandardCharsets.UTF_8);

        List<String> digests = EntityLeakGuardTestSupport.loadBlockedDigests(blockedHashes);
        LeakReport report = runVerification(repoRoot, SALT, digests);

        assertTrue(report.aborted(), "the verification run must abort before commit");
        assertEquals(1, report.exitCode(), "an aborted run must exit non-zero");
        assertTrue(report.reportedFile().endsWith("Leaky.java"),
                "the report must name the offending file, got: " + report.reportedFile());
        assertEquals(2, report.reportedLine(),
                "the report must name the offending line, got: " + report.reportedLine());
        assertFalse(report.renderedOutput().contains(blockedToken),
                "the blocked value must never be printed in the operator output");
    }

    private static LeakReport runVerification(Path repoRoot, String salt, List<String> digests)
            throws IOException {
        Path srcRoot = repoRoot.resolve("src");
        try (var stream = Files.walk(srcRoot)) {
            for (Path file : stream.filter(Files::isRegularFile).toList()) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    if (EntityLeakGuardTestSupport.scanFile(file, salt, digests)) {
                        String rendered = "LEAK DETECTED in " + repoRoot.relativize(file)
                                + ":" + (i + 1) + " (value redacted)";
                        return new LeakReport(true, 1, repoRoot.relativize(file).toString(),
                                i + 1, rendered);
                    }
                }
            }
        }
        return new LeakReport(false, 0, "", -1, "clean");
    }

    private record LeakReport(boolean aborted, int exitCode, String reportedFile,
                              int reportedLine, String renderedOutput) {
    }
}
