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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: the PR audit step must be refused when the tree leaks a blocked token.
 *
 * <p>Drives the real guard script against a seeded leaking tree and asserts a non-zero exit code,
 * which is the contract the PR audit step relies on to block the merge.
 */
class AuditPrLeakGateIntegrationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String INJECTED_TOKEN_SEED = "eneik-audit-pr-fixture-token";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("PR audit step is refused on a seeded leaking tree")
    void prAuditStepIsRefusedOnLeakingTree() throws Exception {
        Path repoRoot = repositoryRoot();
        Assumptions.assumeTrue(Files.isRegularFile(repoRoot.resolve(GUARD_SCRIPT)),
                "entity_leak_guard.py not present in this checkout");

        String injectedToken = INJECTED_TOKEN_SEED;
        String injectedHash = sha256Hex(injectedToken);

        Path seededTree = tempDir.resolve("pr-tree");
        Files.createDirectories(seededTree.resolve("docs"));
        Files.writeString(seededTree.resolve("docs").resolve("leak.md"),
                "# Fixture\n\nblocked reference: " + injectedToken + "\n",
                StandardCharsets.UTF_8);

        Path blockedHashes = tempDir.resolve("blocked_hashes.json");
        Files.writeString(blockedHashes, "{\"blocked_hashes\": [\"" + injectedHash + "\"]}\n",
                StandardCharsets.UTF_8);

        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(repoRoot.resolve(GUARD_SCRIPT).toString());
        command.add("--root");
        command.add(seededTree.toString());
        command.add("--blocked-hashes");
        command.add(blockedHashes.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (Stream<String> lines = process.inputReader(StandardCharsets.UTF_8).lines()) {
            output = String.join("\n", lines.toList());
        }
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }

        assertNotEquals(0, process.exitValue(),
                "PR audit step must be refused (non-zero exit) on a leaking tree; output was:\n"
                        + output);
        assertTrue(output.toLowerCase(Locale.ROOT).contains(injectedHash),
                "refusal report must name the offending hash; output was:\n" + output);
        assertTrue(output.contains("leak.md"),
                "refusal report must name the offending file path; output was:\n" + output);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        return Path.of("").toAbsolutePath();
    }
}
