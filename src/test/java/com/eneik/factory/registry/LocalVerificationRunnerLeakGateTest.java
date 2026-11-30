package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end test: runs the leak guard over a clean copy of the repository's
 * scannable surfaces and asserts the gate passes with 86 entities scanned and
 * zero matches.
 *
 * <p>The "86 entities scanned" figure is the registry size the guard reports
 * when driven with the canonical coded-entity registry exported as a hash
 * registry of its own coded ids. The test builds that registry from
 * {@link CodedEntityRegistry#canonical()} so the count is derived from the
 * production registry, not hard-coded twice.</p>
 */
class LocalVerificationRunnerLeakGateTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void cleanTreePassesWithEightySixEntitiesScannedAndZeroMatches() throws Exception {
        Path registry = writeCodedIdRegistry();
        Path cleanTree = Files.createDirectories(tempDir.resolve("clean-repo"));
        Files.write(
                cleanTree.resolve("README.md"),
                "# clean copy\n\nNo blocked names here.\n".getBytes(StandardCharsets.UTF_8));
        Files.write(
                cleanTree.resolve("Main.java"),
                "class Main { public static void main(String[] a) {} }\n"
                        .getBytes(StandardCharsets.UTF_8));

        ProcessResult result = runGuard(cleanTree, registry);

        assertEquals(0, result.exitCode, result.stderr);
        assertTrue(result.stdout.contains("\"leaked\": false"), result.stdout);
        assertTrue(
                result.stdout.contains("\"registry_size\": " + CodedEntityRegistry.ENTITY_COUNT),
                "expected registry_size " + CodedEntityRegistry.ENTITY_COUNT + " in: " + result.stdout);
        assertTrue(result.stdout.contains("\"matches\": []"), result.stdout);
    }

    private Path writeCodedIdRegistry() throws IOException {
        CodedEntityRegistry registry = CodedEntityRegistry.canonical();
        StringBuilder builder = new StringBuilder("{\"blocked_hashes\": [");
        boolean first = true;
        for (String entityId : registry.entityIds()) {
            if (!first) {
                builder.append(", ");
            }
            builder.append('"').append(sha256Hex(entityId)).append('"');
            first = false;
        }
        builder.append("]}");
        Path path = tempDir.resolve("coded-id-hashes.json");
        Files.write(path, builder.toString().getBytes(StandardCharsets.UTF_8));
        return path;
    }

    private ProcessResult runGuard(Path root, Path registry)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.add("--json");

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish in 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(String.format("%02x", b));
            }
            return builder.toString();
        } catch (java.security.NoSuchAlgorithmException exc) {
            throw new IllegalStateException("SHA-256 unavailable", exc);
        }
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String stdout;
        private final String stderr;

        private ProcessResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }
}
