package com.eneik.factory.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification tests for the entity leak guard: the gate must be proven to
 * FAIL when it must, not only to pass when nothing is wrong.
 */
class EntityLeakGuardFalsificationTest {

    private static String sha256(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static Path writeBlockedHashes(Path dir, String... hashes) throws IOException {
        StringBuilder sb = new StringBuilder("{\"blocked_hashes\":[");
        for (int i = 0; i < hashes.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(hashes[i]).append('"');
        }
        sb.append("]}");
        Path file = dir.resolve("blocked_hashes.json");
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport(@TempDir Path tmp) throws Exception {
        String secret = "injected-blocked-token-" + System.nanoTime();
        String hash = sha256(secret);
        Path blocked = writeBlockedHashes(tmp, hash);

        Path tree = Files.createDirectories(tmp.resolve("tree"));
        Path leaking = tree.resolve("leaking.py");
        Files.writeString(leaking, "TOKEN = \"" + secret + "\"\n", StandardCharsets.UTF_8);

        Path report = tmp.resolve("report.txt");
        int exit = EntityLeakGuardProcess.run(tree, blocked, report);

        assertNotEquals(0, exit, "guard must return non-zero when a blocked token is injected");
        String reportText = Files.readString(report, StandardCharsets.UTF_8);
        assertTrue(reportText.contains(hash), "report must name the hash");
        assertTrue(reportText.contains("leaking.py"), "report must name the file path");
        assertFalse(reportText.contains(secret),
                "report must never echo the plaintext blocked token");
    }

    @Test
    void cleanTreeProducesZeroExit(@TempDir Path tmp) throws Exception {
        String hash = sha256("never-present-token");
        Path blocked = writeBlockedHashes(tmp, hash);
        Path tree = Files.createDirectories(tmp.resolve("tree"));
        Files.writeString(tree.resolve("clean.py"), "VALUE = 1\n", StandardCharsets.UTF_8);

        Path report = tmp.resolve("report.txt");
        int exit = EntityLeakGuardProcess.run(tree, blocked, report);

        assertEquals(0, exit, "guard must pass on a clean tree");
    }

    @Test
    void malformedCatalogueIsRejectedNotSilentlyPassed(@TempDir Path tmp) throws Exception {
        Path blocked = tmp.resolve("blocked_hashes.json");
        Files.writeString(blocked, "{not-json", StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tmp.resolve("tree"));
        Files.writeString(tree.resolve("clean.py"), "VALUE = 1\n", StandardCharsets.UTF_8);

        Path report = tmp.resolve("report.txt");
        int exit = EntityLeakGuardProcess.run(tree, blocked, report);

        assertNotEquals(0, exit, "malformed catalogue must not be treated as a clean pass");
    }

    @Test
    void noTestDependsOnPlaintextBlockedNameInRepository() throws IOException {
        Path repoRoot = Path.of("").toAbsolutePath();
        Path blocked = repoRoot.resolve("docs/factory-2.0/blocked_hashes.json");
        if (!Files.exists(blocked)) {
            return;
        }
        String catalogue = Files.readString(blocked, StandardCharsets.UTF_8);
        List<String> forbidden = List.of("AutoMergeService", "SixSigmaAudit", "TaskPlan");
        for (String name : forbidden) {
            assertFalse(catalogue.contains(name),
                    "blocked hash catalogue must not contain plaintext name: " + name);
        }
    }
}
