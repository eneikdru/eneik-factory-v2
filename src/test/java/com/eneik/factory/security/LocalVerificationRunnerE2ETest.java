package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end test: runs LocalVerificationRunner on a clean copy of the
 * repository and asserts the gate passes and the committed audit report
 * shows 86 entities scanned with 0 matches.
 *
 * <p>Popper D008 / Tarski T-schema: the PASS status is true iff the gate
 * actually ran and produced the expected report, not merely because CI said so.
 */
class LocalVerificationRunnerE2ETest {

    private static final int EXPECTED_ENTITIES = 86;

    @Test
    void runnerPassesOnCleanRepositoryCopy(@TempDir Path tmp) throws Exception {
        Path repoRoot = locateRepoRoot();
        Path copy = tmp.resolve("clean-copy");
        copyTree(repoRoot, copy);

        Path script = locateScript("local_verification_runner.py");
        Path report = tmp.resolve("audit-report.json");
        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                script.toString(),
                "--root", copy.toString(),
                "--report", report.toString());
        pb.redirectErrorStream(true);
        Process proc = pb.start();
        String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(proc.waitFor(120, TimeUnit.SECONDS), "runner must terminate within 120s");
        assertEquals(0, proc.exitValue(), "clean copy must pass; output=" + output);

        assertTrue(Files.exists(report), "runner must write the audit report");
        String reportJson = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(
                reportJson.contains("\"scanned\": " + EXPECTED_ENTITIES)
                        || reportJson.contains("\"scanned\":" + EXPECTED_ENTITIES),
                "report must show " + EXPECTED_ENTITIES + " entities scanned; report=" + reportJson);
        assertTrue(
                reportJson.contains("\"matches\": []") || reportJson.contains("\"matches\":[]"),
                "report must show 0 matches; report=" + reportJson);
    }

    private static Path locateRepoRoot() throws IOException {
        Path cwd = Path.of("").toAbsolutePath();
        Path p = cwd;
        while (p != null) {
            if (Files.exists(p.resolve("scripts/entity_leak_guard.py"))
                    && Files.exists(p.resolve("docs/factory-2.0/blocked_hashes.json"))) {
                return p;
            }
            p = p.getParent();
        }
        throw new IOException("could not locate repo root from " + cwd);
    }

    private static Path locateScript(String name) throws IOException {
        Path root = locateRepoRoot();
        Path candidate = root.resolve("scripts").resolve(name);
        if (!Files.exists(candidate)) {
            throw new IOException("missing script: " + candidate);
        }
        return candidate;
    }

    private static void copyTree(Path src, Path dst) throws IOException {
        Files.walk(src)
                .forEach(
                        path -> {
                            try {
                                Path rel = src.relativize(path);
                                String relStr = rel.toString();
                                if (relStr.startsWith(".git")
                                        || relStr.startsWith("target")
                                        || relStr.startsWith("node_modules")
                                        || relStr.startsWith(".eneik")) {
                                    return;
                                }
                                Path target = dst.resolve(rel);
                                if (Files.isDirectory(path)) {
                                    Files.createDirectories(target);
                                } else {
                                    Files.createDirectories(target.getParent());
                                    Files.copy(path, target);
                                }
                            } catch (IOException e) {
                                throw new RuntimeException(e);
                            }
                        });
    }
}
