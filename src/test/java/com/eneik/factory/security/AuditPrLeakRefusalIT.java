package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drives scripts/audit_pr.py against a seeded leaking tree and asserts the PR
 * step is refused with a non-zero exit code, then against a clean tree and asserts it passes.
 *
 * <p>Skipped automatically when python3 or the audit script is absent, so the suite stays honest
 * about what it actually executed rather than silently passing.
 */
class AuditPrLeakRefusalIT {

    private static final Path AUDIT_SCRIPT = Path.of("scripts", "audit_pr.py");

    static boolean auditScriptAvailable() {
        return Files.isRegularFile(AUDIT_SCRIPT) && pythonAvailable();
    }

    private static boolean pythonAvailable() {
        try {
            Process p = new ProcessBuilder("python3", "--version")
                    .redirectErrorStream(true)
                    .start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return false;
        }
    }

    private static String sha256Hex(String value) {
        try {
            byte[] raw = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(raw.length * 2);
            for (byte b : raw) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    @Test
    @EnabledIf("auditScriptAvailable")
    @DisplayName("audit_pr.py refuses a seeded leaking tree with a non-zero exit code")
    void leakingTreeIsRefused(@TempDir Path tree) throws Exception {
        String blockedHash = sha256Hex("blocked-token-" + Integer.toHexString(0x5EED_1EA5));

        Path registry = tree.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\n  \"blocked_hashes\": [\"" + blockedHash + "\"]\n}\n",
                StandardCharsets.UTF_8);

        Path leaking = tree.resolve("src/leaking.txt");
        Files.createDirectories(leaking.getParent());
        Files.writeString(leaking, "payload " + blockedHash + " payload\n", StandardCharsets.UTF_8);

        ProcessResult result = runAudit(tree, registry);

        assertNotEquals(0, result.exitCode(),
                "audit_pr.py must refuse a leaking tree; stdout=" + result.output());
        assertTrue(result.output().contains(blockedHash),
                "refusal report must name the offending hash; stdout=" + result.output());
    }

    @Test
    @EnabledIf("auditScriptAvailable")
    @DisplayName("audit_pr.py passes a clean tree with exit code 0")
    void cleanTreePasses(@TempDir Path tree) throws Exception {
        String blockedHash = sha256Hex("blocked-token-" + Integer.toHexString(0x5EED_1EA5));

        Path registry = tree.resolve("blocked_hashes.json");
        Files.writeString(registry,
                "{\n  \"blocked_hashes\": [\"" + blockedHash + "\"]\n}\n",
                StandardCharsets.UTF_8);

        Path clean = tree.resolve("src/clean.txt");
        Files.createDirectories(clean.getParent());
        Files.writeString(clean, "nothing to see here\n", StandardCharsets.UTF_8);

        ProcessResult result = runAudit(tree, registry);

        assertEquals(0, result.exitCode(),
                "audit_pr.py must pass a clean tree; stdout=" + result.output());
    }

    private record ProcessResult(int exitCode, String output) {}

    private static ProcessResult runAudit(Path tree, Path registry) throws Exception {
        Process process = new ProcessBuilder(
                "python3",
                AUDIT_SCRIPT.toAbsolutePath().toString(),
                "--root", tree.toAbsolutePath().toString(),
                "--blocked-hashes", registry.toAbsolutePath().toString())
                .redirectErrorStream(true)
                .start();

        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("audit_pr.py did not finish within 60s");
        }
        return new ProcessResult(process.exitValue(), output);
    }
}
