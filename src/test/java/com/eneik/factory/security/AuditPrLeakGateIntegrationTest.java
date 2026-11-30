package com.eneik.factory.security;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration test: drive scripts/audit_pr.py against a seeded leaking tree and assert the PR step
 * is refused with a non-zero exit code.
 *
 * <p>This is the falsification of the wiring, not of the guard itself: the guard may be correct and
 * still be unreachable from the PR audit path. A check placed on a path the defect does not take is
 * not a check.
 */
class AuditPrLeakGateIntegrationTest {

    private static final Path REPO_ROOT = Path.of("").toAbsolutePath();
    private static final Path AUDIT_PR = REPO_ROOT.resolve("scripts/audit_pr.py");
    private static final Path BLOCKED_HASHES = REPO_ROOT.resolve("docs/factory-2.0/blocked_hashes.json");
    private static final Pattern HASH_LITERAL = Pattern.compile("[0-9a-fA-F]{32,64}");

    @TempDir
    Path tempDir;

    private String injectedHash;

    @BeforeEach
    void loadBlockedHash() throws IOException {
        assertTrue(Files.isRegularFile(BLOCKED_HASHES),
                "blocked hash catalogue must exist at " + BLOCKED_HASHES);
        String raw = Files.readString(BLOCKED_HASHES, StandardCharsets.UTF_8);
        Matcher matcher = HASH_LITERAL.matcher(raw);
        List<String> found = new ArrayList<>();
        while (matcher.find()) {
            found.add(matcher.group().toLowerCase());
        }
        assertTrue(!found.isEmpty(), "blocked hash catalogue must contain at least one hash");
        this.injectedHash = found.get(0);
    }

    @Test
    @DisplayName("audit_pr.py refuses a seeded leaking tree with a non-zero exit code")
    void auditPrRefusesLeakingTree() throws Exception {
        assertTrue(Files.isRegularFile(AUDIT_PR),
                "scripts/audit_pr.py must exist; the PR gate cannot be exercised without it");

        Path seededTree = tempDir.resolve("seeded-leak");
        Files.createDirectories(seededTree.resolve("src/main/java"));
        Files.writeString(seededTree.resolve("src/main/java/SeededLeak.java"),
                "class SeededLeak { String token = \"" + injectedHash + "\"; }\n",
                StandardCharsets.UTF_8);

        ProcessBuilder builder = new ProcessBuilder(
                "python3", AUDIT_PR.toString(), "--root", seededTree.toString());
        builder.directory(REPO_ROOT.toFile());
        Process process = builder.start();
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();

        assertNotEquals(0, exitCode,
                "audit_pr.py must refuse a leaking tree; stdout=" + stdout + " stderr=" + stderr);
        String combined = (stdout + stderr).toLowerCase();
        assertTrue(combined.contains(injectedHash),
                "refusal must name the offending hash; output=" + combined);
    }
}
