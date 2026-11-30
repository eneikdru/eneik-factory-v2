package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test that drives the PR audit gate against a seeded leaking tree.
 *
 * <p>When the tree contains a blocked token, the PR step must be refused and the
 * process exit code must be non-zero. The test seeds the leak itself so it does not
 * depend on any plaintext blocked name existing inside the repository.
 */
class AuditPrLeakingTreeIntegrationTest {

    private static final String SEEDED_BLOCKED_PLAINTEXT = "AurelianForbiddenMarker";

    @TempDir
    Path tempDir;

    @Test
    void auditPrRefusesSeededLeakingTree() throws Exception {
        Path script = locateAuditScript();
        Path blockedHashes = writeBlockedHashes(sha256Hex(SEEDED_BLOCKED_PLAINTEXT));
        Path tree = Files.createDirectories(tempDir.resolve("seeded-tree"));
        Files.writeString(
                tree.resolve("leak.txt"),
                "seeded leak: " + SEEDED_BLOCKED_PLAINTEXT + "\n",
                StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(script.toString());
        command.add("--root");
        command.add(tree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        assertNotEquals(0, exitCode, "PR audit step must be refused on a leaking tree");
        assertTrue(
                output.toLowerCase().contains("refus")
                        || output.toLowerCase().contains("fail")
                        || output.toLowerCase().contains("match"),
                "audit output must indicate refusal or a match, got: " + output);
    }

    private Path writeBlockedHashes(String hash) throws IOException {
        Path file = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                file,
                "{\n  \"blocked_hashes\": [\n    \"" + hash + "\"\n  ]\n}\n",
                StandardCharsets.UTF_8);
        return file;
    }

    private Path locateAuditScript() throws IOException {
        Path direct = Path.of("scripts", "audit_pr.py");
        if (Files.isRegularFile(direct)) {
            return direct.toAbsolutePath();
        }
        try (Stream<Path> walk = Files.walk(Path.of("."), 4)) {
            return walk.filter(p -> p.getFileName().toString().equals("audit_pr.py"))
                    .findFirst()
                    .orElseThrow(() -> new IOException("audit_pr.py not found"))
                    .toAbsolutePath();
        }
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
