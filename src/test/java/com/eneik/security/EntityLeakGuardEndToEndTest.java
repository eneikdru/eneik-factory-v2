package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey: run the real guard script against a repository
 * containing a leak and assert that (a) the run aborts before commit, (b) the
 * operator sees the offending file and line, and (c) the blocked value itself
 * is never printed.
 *
 * The test is skipped when python3 is unavailable so it never produces a
 * false green on a machine that cannot run the script.
 */
class EntityLeakGuardEndToEndTest {

    private static final String FIXED_SALT = "e2e-fixed-salt";

    @TempDir
    Path repoRoot;

    static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version")
                    .redirectErrorStream(true).start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static String saltedDigest(String salt, String token) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        md.update(salt.getBytes(StandardCharsets.UTF_8));
        md.update((byte) 0);
        md.update(token.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    @Test
    @EnabledIf("com.eneik.security.EntityLeakGuardEndToEndTest#pythonAvailable")
    void leakAbortsRunAndReportsFileAndLineWithoutPrintingValue() throws Exception {
        // Seed a blocked hash for a token we will place in a source file.
        String blockedToken = "ENT-007";
        Path blocked = repoRoot.resolve("blocked_hashes.json");
        Files.write(blocked, ("{\n  \"hashes\": [\"" + saltedDigest(FIXED_SALT, blockedToken)
                + "\"]\n}\n").getBytes(StandardCharsets.UTF_8));

        Path leaky = repoRoot.resolve("src/main/java/com/example/Leaky.java");
        Files.createDirectories(leaky.getParent());
        Files.write(leaky, ("class Leaky {\n  String t = \"" + blockedToken + "\";\n}\n")
                .getBytes(StandardCharsets.UTF_8));

        // Locate the real guard script relative to the project root.
        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        assertTrue(Files.exists(script), "guard script must exist at " + script);

        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(),
                "--root", repoRoot.toString(),
                "--blocked", blocked.toString(),
                "--salt", FIXED_SALT);
        pb.redirectErrorStream(true);
        Process proc = pb.start();
        String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = proc.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "guard run must terminate");

        int exit = proc.exitValue();
        assertEquals(1, exit, "leak must abort the run with exit code 1; output:\n" + output);
        assertTrue(output.contains("Leaky.java"),
                "operator must see the offending file; output:\n" + output);
        assertTrue(output.matches("(?s).*:2.*") || output.contains("line 2"),
                "operator must see the offending line; output:\n" + output);
        assertFalse(output.contains(blockedToken),
                "blocked value must never be printed; output:\n" + output);
    }

    @Test
    @EnabledIf("com.eneik.security.EntityLeakGuardEndToEndTest#pythonAvailable")
    void cleanRepositoryPasses() throws Exception {
        Path blocked = repoRoot.resolve("blocked_hashes.json");
        Files.write(blocked, ("{\n  \"hashes\": [\"" + saltedDigest(FIXED_SALT, "ENT-007")
                + "\"]\n}\n").getBytes(StandardCharsets.UTF_8));
        Path clean = repoRoot.resolve("src/main/java/com/example/Clean.java");
        Files.createDirectories(clean.getParent());
        Files.write(clean, "class Clean { String t = \"ENT-001\"; }\n"
                .getBytes(StandardCharsets.UTF_8));

        Path script = Path.of("scripts", "entity_leak_guard.py").toAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(),
                "--root", repoRoot.toString(),
                "--blocked", blocked.toString(),
                "--salt", FIXED_SALT);
        pb.redirectErrorStream(true);
        Process proc = pb.start();
        String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(proc.waitFor(60, TimeUnit.SECONDS));
        assertEquals(0, proc.exitValue(), "clean repo must pass; output:\n" + output);
    }
}
