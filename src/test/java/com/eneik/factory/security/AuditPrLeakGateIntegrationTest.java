package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drives scripts/audit_pr.py against a seeded leaking tree and
 * asserts the PR step is refused with a non-zero exit code.
 *
 * <p>The blocked token is generated at runtime from a fixed seed; only its hash
 * is written to the fixture catalogue, so no plaintext blocked name exists in
 * the repository.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String FIXTURE_SEED = "eneik-audit-pr-fixture-seed-v1";

    @Test
    void auditPrRefusesLeakingTree(@TempDir Path tempDir) throws Exception {
        Path auditScript = Path.of("scripts", "audit_pr.py");
        assertTrue(Files.exists(auditScript), "scripts/audit_pr.py must exist");

        String plaintext = "blocked-token-" + FIXTURE_SEED;
        String hash = sha256Hex(plaintext);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked\": [\"" + hash + "\"]}", StandardCharsets.UTF_8);

        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Files.writeString(tree.resolve("Leaking.java"),
                "class Leaking { String s = \"" + plaintext + "\"; }", StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(auditScript.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        assertNotEquals(0, exitCode, "audit_pr.py must refuse a leaking tree; output was:\n" + output);
        assertTrue(output.toLowerCase().contains("leak") || output.toLowerCase().contains("blocked"),
                "refusal output must mention the leak; output was:\n" + output);
    }

    private static String sha256Hex(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
