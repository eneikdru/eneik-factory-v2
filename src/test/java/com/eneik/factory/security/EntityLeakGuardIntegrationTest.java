package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration-level verification of {@code scripts/entity_leak_guard.py}.
 *
 * <p>Each test seeds a throwaway fixture directory (a stand-in for a branch
 * checkout), writes a blocked-hash file and a candidate source file, then runs
 * the real guard script as a subprocess. The assertions are on the observable
 * outcome: exit code, and whether the offending file/line is reported without
 * echoing the blocked value.
 *
 * <p>Falsification intent (Popper D008): {@link #seededBlockedTokenProducesBlockedOutcome()}
 * seeds a token that IS blocked and asserts the guard fails; a guard that
 * silently passes everything fails this test. {@link #cleanBranchProducesAllowedOutcome()}
 * seeds a clean branch and asserts the guard passes; a guard that always fails
 * fails this test. Together they pin the guard to the actual condition rather
 * than to a constant.
 */
class EntityLeakGuardIntegrationTest {

    private static final Path GUARD_SCRIPT = Path.of("scripts", "entity_leak_guard.py");
    private static final String SALT = "integration-test-salt";

    @Test
    void seededBlockedTokenProducesBlockedOutcome(@TempDir Path fixture) throws Exception {
        Path blockedFile = fixture.resolve("blocked_hashes.json");
        Path sourceFile = fixture.resolve("src/Leaky.java");
        Files.createDirectories(sourceFile.getParent());

        String blockedToken = "ENT-777";
        writeBlockedFile(blockedFile, List.of(blockedToken));
        Files.writeString(sourceFile,
                "class Leaky {\n"
                        + "    String name = \"" + blockedToken + "\";\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(fixture, blockedFile, sourceFile);

        assertEquals(1, result.exitCode,
                "guard must exit non-zero when a blocked token is present; stderr=" + result.stderr);
        assertTrue(result.stdout.contains("Leaky.java"),
                "guard must name the offending file; stdout=" + result.stdout);
        assertTrue(result.stdout.contains(":2") || result.stdout.contains("line 2"),
                "guard must name the offending line; stdout=" + result.stdout);
        assertFalse(result.stdout.contains(blockedToken),
                "guard must not echo the blocked value; stdout=" + result.stdout);
    }

    @Test
    void cleanBranchProducesAllowedOutcome(@TempDir Path fixture) throws Exception {
        Path blockedFile = fixture.resolve("blocked_hashes.json");
        Path sourceFile = fixture.resolve("src/Clean.java");
        Files.createDirectories(sourceFile.getParent());

        writeBlockedFile(blockedFile, List.of("ENT-777"));
        Files.writeString(sourceFile,
                "class Clean {\n"
                        + "    String name = \"ENT-001\";\n"
                        + "}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(fixture, blockedFile, sourceFile);

        assertEquals(0, result.exitCode,
                "guard must exit zero on a clean branch; stderr=" + result.stderr);
        assertFalse(result.stdout.contains("Leaky.java"),
                "clean branch must not be reported as offending; stdout=" + result.stdout);
    }

    @Test
    void malformedBlockedFileDoesNotCrashGuard(@TempDir Path fixture) throws Exception {
        Path blockedFile = fixture.resolve("blocked_hashes.json");
        Path sourceFile = fixture.resolve("src/Clean.java");
        Files.createDirectories(sourceFile.getParent());

        Files.writeString(blockedFile,
                "# comment\n\nnot-a-digest ENT-001\n",
                StandardCharsets.UTF_8);
        Files.writeString(sourceFile, "class Clean {}\n", StandardCharsets.UTF_8);

        GuardResult result = runGuard(fixture, blockedFile, sourceFile);

        assertTrue(result.exitCode == 0 || result.exitCode == 1,
                "malformed blocked file must not produce an error exit; exit=" + result.exitCode
                        + " stderr=" + result.stderr);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void writeBlockedFile(Path path, List<String> tokens) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String token : tokens) {
            sb.append(saltedDigest(SALT, token)).append(' ').append(token).append('\n');
        }
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }

    private static String saltedDigest(String salt, String token) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            md.update(salt.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(token.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static GuardResult runGuard(Path cwd, Path blockedFile, Path sourceFile) throws Exception {
        assertTrue(Files.exists(GUARD_SCRIPT), "guard script must exist at " + GUARD_SCRIPT);
        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                GUARD_SCRIPT.toAbsolutePath().toString(),
                "--blocked", blockedFile.toAbsolutePath().toString(),
                "--salt", SALT,
                "--scan", sourceFile.toAbsolutePath().toString());
        pb.directory(cwd.toFile());
        pb.redirectErrorStream(false);
        Process process = pb.start();
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        assertTrue(finished, "guard script must finish within 30s");
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        assertNotNull(stdout);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
