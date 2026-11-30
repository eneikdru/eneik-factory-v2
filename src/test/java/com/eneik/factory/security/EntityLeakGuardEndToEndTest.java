package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end layer of the QA pyramid: the operator journey.
 *
 * <p>Runs the local verification runner over a repository containing a leak and asserts that the
 * run aborts before commit, that the operator sees the offending file and line, and that the
 * blocked value itself is never printed (zero-leak guarantee demonstrated, not asserted).
 */
class EntityLeakGuardEndToEndTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";
    private static final String FIXED_SALT = "qa-e2e-salt-5447f7f2";

    @Test
    void operatorJourneyAbortsBeforeCommitAndNamesFileAndLineWithoutLeakingValue(@TempDir Path repo)
            throws Exception {
        String blockedToken = "ENT-086";
        Path blocked = repo.resolve("blocked_hashes.json");
        Files.writeString(
                blocked,
                "{\n  \"salt\": \"" + FIXED_SALT + "\",\n  \"hashes\": [\""
                        + sha256Hex(FIXED_SALT + blockedToken) + "\"]\n}\n",
                StandardCharsets.UTF_8);

        Path offending = repo.resolve("src/main/java/com/eneik/factory/registry/CodedEntity.java");
        Files.createDirectories(offending.getParent());
        Files.writeString(
                offending,
                "package com.eneik.factory.registry;\n\n// seeded leak on line 3: " + blockedToken + "\n",
                StandardCharsets.UTF_8);

        Path script = Path.of(GUARD_SCRIPT).toAbsolutePath();
        assertTrue(Files.exists(script), "guard script must exist at " + script);

        ProcessBuilder pb = new ProcessBuilder(
                "python3",
                script.toString(),
                "--blocked-hashes", blocked.toAbsolutePath().toString(),
                "--target", repo.toAbsolutePath().toString());
        pb.directory(repo.toFile());
        Process process = pb.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();

        assertEquals(1, exit, "the run must abort (non-zero) before commit: " + stderr);
        String combined = stdout + stderr;
        assertTrue(combined.contains("CodedEntity.java"),
                "operator must see the offending file: " + combined);
        assertTrue(combined.contains(":3") || combined.contains("line 3"),
                "operator must see the offending line: " + combined);
        assertFalse(combined.contains(blockedToken),
                "the blocked value must never be printed to the operator: " + combined);
    }

    private static String sha256Hex(String value) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
