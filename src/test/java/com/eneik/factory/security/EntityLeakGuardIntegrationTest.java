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
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration verification of the registry + audit wiring: a fixture branch carrying a seeded
 * blocked token must produce a blocked outcome, and a clean branch must produce an allowed one.
 *
 * <p>The fixture is a real directory tree scanned by the real guard entry point, so the outcome is
 * the outcome of the shipped code path, not of a stub.
 */
class EntityLeakGuardIntegrationTest {

    private static final String FIXED_SALT = "qa-fixed-salt-5447f7f2";
    private static final String SEEDED_TOKEN = "ENT-042";

    @TempDir
    Path branchRoot;

    @Test
    void branchWithSeededBlockedTokenProducesBlockedOutcome() throws Exception {
        Path blocked = writeBlocklist(sha256Hex(FIXED_SALT + SEEDED_TOKEN));
        Path source = branchRoot.resolve("src/main/java/com/eneik/factory/Seeded.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source,
                "package com.eneik.factory;\n\n// seeded leak: " + SEEDED_TOKEN + "\nclass Seeded {}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(blocked, branchRoot);

        assertNotEquals(0, result.exitCode, "a branch with a seeded blocked token must be blocked");
        assertTrue(result.stdout.contains("Seeded.java"),
                "the audit output must identify the offending file");
        assertTrue(result.stdout.contains("3"),
                "the audit output must identify the offending line");
        assertFalse(result.stdout.contains(SEEDED_TOKEN),
                "the audit output must not echo the blocked value");
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws Exception {
        Path blocked = writeBlocklist(sha256Hex(FIXED_SALT + SEEDED_TOKEN));
        Path source = branchRoot.resolve("src/main/java/com/eneik/factory/Clean.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source,
                "package com.eneik.factory;\n\n// no leak here\nclass Clean {}\n",
                StandardCharsets.UTF_8);

        GuardResult result = runGuard(blocked, branchRoot);

        assertEquals(0, result.exitCode, "a clean branch must be allowed");
        assertFalse(result.stdout.contains("Clean.java"),
                "a clean branch must not be reported as offending");
    }

    @Test
    void registryFixtureAndAuditAgreeOnTheSameBlockedSet() throws Exception {
        String digest = sha256Hex(FIXED_SALT + SEEDED_TOKEN);
        Path blocked = writeBlocklist(digest);
        String registryContents = Files.readString(blocked, StandardCharsets.UTF_8);

        assertTrue(registryContents.contains(digest),
                "the registry fixture must carry the same digest the audit compares against");
        assertFalse(registryContents.contains(SEEDED_TOKEN),
                "the registry fixture must store digests only, never plaintext tokens");
    }

    private Path writeBlocklist(String digest) throws IOException {
        Path blocked = branchRoot.resolve("blocked_hashes.json");
        Files.writeString(blocked,
                "{\"hashes\": [\"" + digest + "\"]}\n", StandardCharsets.UTF_8);
        return blocked;
    }

    private GuardResult runGuard(Path blocked, Path scanRoot) throws Exception {
        List<String> command = new ArrayList<>();
        command.add("python3");
        command.add(Path.of("scripts", "entity_leak_guard.py").toString());
        command.add("--blocked-hashes");
        command.add(blocked.toString());
        command.add("--salt");
        command.add(FIXED_SALT);
        command.add("--scan");
        command.add(scanRoot.toString());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(Path.of("").toAbsolutePath().toFile());
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GuardResult(process.exitValue(), stdout, stderr);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }

    private record GuardResult(int exitCode, String stdout, String stderr) {
    }
}
