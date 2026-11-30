package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drives scripts/audit_pr.py against a seeded leaking tree
 * and asserts the PR step is refused with a non-zero exit code.
 *
 * <p>Popper D008: the gate is proven to fail when it must, not only to pass
 * when nothing is wrong.
 */
class AuditPrIntegrationTest {

    private static final String BLOCKED_HASH =
            "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08";

    @Test
    void auditPrRefusesSeededLeakingTree(@TempDir Path tmp) throws Exception {
        Path root = tmp.resolve("repo");
        Files.createDirectories(root.resolve("docs/factory-2.0"));
        Files.writeString(
                root.resolve("docs/factory-2.0/blocked_hashes.json"),
                "{\"blocked\": [\"" + BLOCKED_HASH + "\"]}",
                StandardCharsets.UTF_8);

        Path leaking = root.resolve("src/leaking.txt");
        Files.createDirectories(leaking.getParent());
        Files.writeString(leaking, "token=" + BLOCKED_HASH + "\n", StandardCharsets.UTF_8);

        Path script = locateScript("audit_pr.py");
        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(), "--root", root.toString());
        pb.redirectErrorStream(true);
        Process proc = pb.start();
        String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = proc.waitFor(60, TimeUnit.SECONDS);
        assertTrue(finished, "audit_pr.py must terminate within 60s");
        int exit = proc.exitValue();

        assertNotEquals(0, exit, "audit_pr.py must exit non-zero on a leaking tree; output=" + output);
        assertTrue(output.contains(BLOCKED_HASH), "report must name the blocked hash");
        assertTrue(output.contains("leaking.txt"), "report must name the leaking file path");
    }

    @Test
    void auditPrPassesCleanTree(@TempDir Path tmp) throws Exception {
        Path root = tmp.resolve("repo");
        Files.createDirectories(root.resolve("docs/factory-2.0"));
        Files.writeString(
                root.resolve("docs/factory-2.0/blocked_hashes.json"),
                "{\"blocked\": [\"" + BLOCKED_HASH + "\"]}",
                StandardCharsets.UTF_8);
        Path clean = root.resolve("src/clean.txt");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "nothing here\n", StandardCharsets.UTF_8);

        Path script = locateScript("audit_pr.py");
        ProcessBuilder pb = new ProcessBuilder(
                "python3", script.toString(), "--root", root.toString());
        pb.redirectErrorStream(true);
        Process proc = pb.start();
        String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(proc.waitFor(60, TimeUnit.SECONDS));
        assertEquals(0, proc.exitValue(), "clean tree must pass; output=" + output);
    }

    private static Path locateScript(String name) throws IOException {
        Path cwd = Path.of("").toAbsolutePath();
        Path candidate = cwd.resolve("scripts").resolve(name);
        if (Files.exists(candidate)) {
            return candidate;
        }
        Path parent = cwd.getParent();
        while (parent != null) {
            Path p = parent.resolve("scripts").resolve(name);
            if (Files.exists(p)) {
                return p;
            }
            parent = parent.getParent();
        }
        throw new IOException("could not locate scripts/" + name + " from " + cwd);
    }
}
