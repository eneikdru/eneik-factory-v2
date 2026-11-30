package com.eneik.factory.verification;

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
 * Integration tests driving {@link LocalVerificationRunner} against a seeded tree.
 *
 * <p>Popper D008: the gate must be proven to refuse a leaking tree, not only to
 * pass a clean one. The seeded tree contains a blocked hash token and the run
 * must return a non-zero exit code.
 */
class LocalVerificationRunnerTest {

    @TempDir
    Path tempDir;

    private void seedGuard(Path root, List<String> blockedHashes) throws IOException {
        Path scripts = Files.createDirectories(root.resolve("scripts"));
        Path docs = Files.createDirectories(root.resolve("docs/factory-2.0"));

        String guardSource = """
                def contains_blocked_hash(content, token_hash):
                    return token_hash in content
                """;
        Files.writeString(scripts.resolve("entity_leak_guard.py"), guardSource, StandardCharsets.UTF_8);

        StringBuilder catalogue = new StringBuilder("{\"hashes\": [");
        for (int i = 0; i < blockedHashes.size(); i++) {
            if (i > 0) {
                catalogue.append(", ");
            }
            catalogue.append('"').append(blockedHashes.get(i)).append('"');
        }
        catalogue.append("]}");
        Files.writeString(docs.resolve("blocked_hashes.json"), catalogue.toString(), StandardCharsets.UTF_8);

        Path auditScript = root.resolve("scripts/audit_pr.py");
        Files.copy(Path.of("scripts/audit_pr.py"), auditScript);
    }

    @Test
    void leakingTreeIsRefusedWithNonZeroExit() throws IOException {
        String blockedHash = "deadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef";
        seedGuard(tempDir, List.of(blockedHash));
        Files.writeString(tempDir.resolve("leaking.txt"), "token " + blockedHash, StandardCharsets.UTF_8);

        LocalVerificationRunner runner = new LocalVerificationRunner(tempDir);
        LocalVerificationRunner.VerificationResult result = runner.run();

        assertEquals(1, result.exitCode(), "leaking tree must be refused with exit code 1");
        assertFalse(result.passed(), "leaking tree must not pass the gate");
        assertTrue(result.stderr().contains(blockedHash), "report must name the hash");
        assertTrue(result.stderr().contains("leaking.txt"), "report must name the file path");
    }

    @Test
    void cleanTreePassesTheGate() throws IOException {
        String blockedHash = "deadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef";
        seedGuard(tempDir, List.of(blockedHash));
        Files.writeString(tempDir.resolve("clean.txt"), "nothing to see here", StandardCharsets.UTF_8);

        LocalVerificationRunner runner = new LocalVerificationRunner(tempDir);
        LocalVerificationRunner.VerificationResult result = runner.run();

        assertEquals(0, result.exitCode(), "clean tree must pass with exit code 0");
        assertTrue(result.passed(), "clean tree must pass the gate");
    }
}
