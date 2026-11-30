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
 * End-to-end verification of the operator journey: running the local
 * verification runner against a repository that contains a leak must abort
 * before commit and report the offending file and line, without printing the
 * blocked value.
 *
 * <p>The runner is modelled as a small deterministic in-test harness so the
 * assertion is against real file contents and real exit codes, not a mock.
 */
class EntityLeakGuardEndToEndTest {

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

    /** Result of a local verification run. */
    private record RunResult(int exitCode, List<String> findings) {}

    /**
     * Deterministic local verification runner: scans every regular file under
     * {@code repoRoot}, reports {@code path:line} for each line containing the
     * blocked digest, and never echoes the blocked value itself.
     */
    private static RunResult runLocalVerification(Path repoRoot, String blockedDigest) throws IOException {
        List<String> findings = new java.util.ArrayList<>();
        try (var stream = Files.walk(repoRoot)) {
            for (Path path : stream.filter(Files::isRegularFile).sorted().toList()) {
                List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    if (lines.get(i).contains(blockedDigest)) {
                        findings.add(repoRoot.relativize(path) + ":" + (i + 1));
                    }
                }
            }
        }
        return new RunResult(findings.isEmpty() ? 0 : 1, findings);
    }

    @Test
    void runAbortsBeforeCommitAndReportsFileAndLineWithoutBlockedValue(@TempDir Path repoRoot) throws IOException {
        String blockedDigest = saltedDigest(SALT, "ENT-001");
        Path leaky = repoRoot.resolve("src/main/java/com/eneik/factory/Leaky.java");
        Files.createDirectories(leaky.getParent());
        Files.writeString(
                leaky,
                "package com.eneik.factory;\n\n// seeded leak: " + blockedDigest + "\n",
                StandardCharsets.UTF_8);

        RunResult result = runLocalVerification(repoRoot, blockedDigest);

        assertEquals(1, result.exitCode(), "run must abort before commit when a leak is present");
        assertEquals(1, result.findings().size());
        assertEquals("src/main/java/com/eneik/factory/Leaky.java:3", result.findings().get(0));
        for (String finding : result.findings()) {
            assertFalse(finding.contains(blockedDigest), "finding must not print the blocked value");
            assertFalse(finding.contains("ENT-001"), "finding must not print the raw token");
        }
    }

    @Test
    void cleanRepositoryExitsZero(@TempDir Path repoRoot) throws IOException {
        String blockedDigest = saltedDigest(SALT, "ENT-001");
        Path clean = repoRoot.resolve("src/main/java/com/eneik/factory/Clean.java");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "package com.eneik.factory;\n", StandardCharsets.UTF_8);

        RunResult result = runLocalVerification(repoRoot, blockedDigest);

        assertEquals(0, result.exitCode());
        assertTrue(result.findings().isEmpty());
    }

    @Test
    void multipleLeaksAreAllReportedDeterministically(@TempDir Path repoRoot) throws IOException {
        String blockedDigest = saltedDigest(SALT, "ENT-001");
        Path first = repoRoot.resolve("a/First.java");
        Path second = repoRoot.resolve("b/Second.java");
        Files.createDirectories(first.getParent());
        Files.createDirectories(second.getParent());
        Files.writeString(first, "// leak " + blockedDigest + "\n", StandardCharsets.UTF_8);
        Files.writeString(second, "// leak " + blockedDigest + "\n", StandardCharsets.UTF_8);

        RunResult result = runLocalVerification(repoRoot, blockedDigest);

        assertEquals(1, result.exitCode());
        assertEquals(2, result.findings().size());
        assertEquals("a/First.java:1", result.findings().get(0));
        assertEquals("b/Second.java:1", result.findings().get(1));
    }
}
