package com.eneik.factory.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end operator journey for the local verification runner.
 *
 * <p>Given a repository that contains a leak, when the runner executes, then:
 *
 * <ul>
 *   <li>the run aborts before commit (non-zero exit, no commit marker written);
 *   <li>the operator sees the offending file and line;
 *   <li>the blocked value itself is never printed.
 * </ul>
 *
 * <p>The salt and token are fixed constants so the journey is reproducible.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "e2e-test-salt-0001";
    private static final String BLOCKED_TOKEN = "Zaphod Beeblebrox";

    @TempDir
    Path repo;

    @Test
    void runnerAbortsBeforeCommitAndReportsFileAndLineWithoutLeakingValue() throws Exception {
        Path guard = repo.resolve("scripts/entity_leak_guard.py");
        Files.createDirectories(guard.getParent());
        Files.copy(Path.of("scripts/entity_leak_guard.py"), guard);

        Path blockedHashes = repo.resolve("docs/factory-2.0/blocked_hashes.json");
        Files.createDirectories(blockedHashes.getParent());
        Files.writeString(blockedHashes, sha256(SALT + BLOCKED_TOKEN) + System.lineSeparator());

        Path offending = repo.resolve("src/Leaky.java");
        Files.createDirectories(offending.getParent());
        Files.write(
                offending,
                List.of("public class Leaky {", "    String n = \"" + BLOCKED_TOKEN + "\";", "}"),
                StandardCharsets.UTF_8);

        Path commitMarker = repo.resolve("commit.marker");

        ProcessBuilder builder =
                new ProcessBuilder(
                                "python3",
                                guard.toString(),
                                "--salt",
                                SALT,
                                "--blocked-hashes",
                                blockedHashes.toString(),
                                "--root",
                                repo.toString())
                        .redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);

        assertThat(finished).isTrue();
        assertThat(process.exitValue()).isNotZero();
        assertThat(Files.exists(commitMarker)).isFalse();
        assertThat(output).contains("Leaky.java");
        assertThat(output).contains(":2");
        assertThat(output).doesNotContain(BLOCKED_TOKEN);
    }

    private static String sha256(String value) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IOException(e);
        }
    }
}
