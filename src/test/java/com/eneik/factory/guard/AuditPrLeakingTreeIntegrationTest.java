package com.eneik.factory.guard;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
 * Integration test: drives the real scripts/audit_pr.py against a seeded leaking tree and asserts
 * that the PR step is refused with a non-zero exit code.
 *
 * <p>The seeded tree contains a fixed SHA-256 hex token that is registered as blocked in the
 * fixture's own blocked-hashes file. No plaintext blocked name is written anywhere, so the test
 * does not depend on a plaintext blocked name existing inside the repository.
 */
class AuditPrLeakingTreeIntegrationTest {

    private static final String INJECTED_BLOCKED_HASH =
            "4b1d7f9a2c6e8b0d3f5a7c9e1b3d5f7a9c1e3b5d7f9a1c3e5b7d9f1a3c5e7b9d";

    @Test
    void auditPrRefusesSeededLeakingTree(@TempDir Path tempDir) throws Exception {
        Path leakingFile = tempDir.resolve("src/main/java/com/eneik/fixture/Leak.java");
        Files.createDirectories(leakingFile.getParent());
        Files.writeString(
                leakingFile,
                "package com.eneik.fixture;\n\n// " + INJECTED_BLOCKED_HASH + "\nfinal class Leak {}\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                blockedHashes,
                "{\"blocked_hashes\": [\"" + INJECTED_BLOCKED_HASH + "\"]}\n",
                StandardCharsets.UTF_8);

        Path script = Path.of("scripts", "audit_pr.py").toAbsolutePath();
        assertTrue(Files.isRegularFile(script), "audit_pr.py must exist at " + script);

        ProcessBuilder builder = new ProcessBuilder(List.of(
                "python3",
                script.toString(),
                "--root",
                tempDir.toString(),
                "--blocked-hashes",
                blockedHashes.toString()));
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py did not finish within 120s");
        }

        assertNotEquals(
                0,
                process.exitValue(),
                "audit_pr.py must refuse a leaking tree; output was: " + output);
        assertTrue(
                output.contains(INJECTED_BLOCKED_HASH),
                "audit_pr.py report must name the offending hash; output was: " + output);
    }
}
