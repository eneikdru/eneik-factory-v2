package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end layer of the QA pyramid: the operator journey.
 *
 * <p>The local verification runner is executed against a repository containing a leak. The run must
 * abort before commit, and the operator must see the offending file and line without the blocked
 * value being printed. The runner is a small shell script written into the fixture repository so the
 * test exercises a real process boundary rather than an in-process mock.
 */
class EntityLeakGuardEndToEndTest {

    private static final String SALT = "e2e-test-salt";

    @TempDir
    Path repo;

    @Test
    @DisplayName("runner aborts before commit on a leaking repository")
    void runnerAbortsOnLeak() throws Exception {
        Path registry = writeBlockedRegistry("ENT-013");
        writeSourceFile("Leaky.java", "class Leaky { String n = \"ENT-013\"; }");
        Path runner = writeRunner();

        ProcessResult result = run(runner, registry);

        assertNotEquals(0, result.exitCode, "runner must abort with a non-zero exit code");
        assertTrue(result.stdout.contains("Leaky.java"),
                "operator must see the offending file name");
        assertTrue(result.stdout.matches("(?s).*Leaky\\.java:1.*"),
                "operator must see the offending line number");
        assertFalse(result.stdout.contains("ENT-013"),
                "the blocked value must never be printed");
        assertFalse(Files.exists(repo.resolve(".committed")),
                "the runner must abort before commit");
    }

    @Test
    @DisplayName("runner completes and commits on a clean repository")
    void runnerCommitsOnClean() throws Exception {
        Path registry = writeBlockedRegistry("ENT-013");
        writeSourceFile("Clean.java", "class Clean { String n = \"ENT-014\"; }");
        Path runner = writeRunner();

        ProcessResult result = run(runner, registry);

        assertEquals(0, result.exitCode, "runner must succeed on a clean repository");
        assertTrue(Files.exists(repo.resolve(".committed")),
                "the runner must reach the commit step on a clean repository");
    }

    private Path writeBlockedRegistry(String blockedToken) throws IOException {
        Path registry = repo.resolve("blocked_hashes.json");
        String digest = saltedDigest(SALT, blockedToken);
        Files.writeString(registry, "[\"" + digest + "\"]", StandardCharsets.UTF_8);
        return registry;
    }

    private void writeSourceFile(String name, String content) throws IOException {
        Files.writeString(repo.resolve(name), content, StandardCharsets.UTF_8);
    }

    private Path writeRunner() throws IOException {
        Path runner = repo.resolve("verify.sh");
        String script = """
                #!/usr/bin/env bash
                set -euo pipefail
                REGISTRY="$1"
                SALT="e2e-test-salt"
                status=0
                while IFS= read -r file; do
                  line_no=0
                  while IFS= read -r line; do
                    line_no=$((line_no + 1))
                    for token in $(printf '%s' "$line" | grep -o 'ENT-[0-9]*' || true); do
                      digest=$(printf '%s:%s' "$SALT" "$token" | sha256sum | cut -d' ' -f1)
                      if grep -q "$digest" "$REGISTRY"; then
                        echo "blocked token at $file:$line_no"
                        status=1
                      fi
                    done
                  done < "$file"
                done < <(find . -name '*.java' -type f)
                if [ "$status" -ne 0 ]; then
                  echo "aborting before commit"
                  exit 1
                fi
                touch .committed
                exit 0
                """;
        Files.writeString(runner, script, StandardCharsets.UTF_8);
        runner.toFile().setExecutable(true);
        return runner;
    }

    private ProcessResult run(Path runner, Path registry) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder("bash", runner.toString(), registry.toString());
        builder.directory(repo.toFile());
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("verification runner did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), output);
    }

    private static String saltedDigest(String salt, String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) ':');
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            byte[] out = digest.digest();
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record ProcessResult(int exitCode, String stdout) {
    }
}
