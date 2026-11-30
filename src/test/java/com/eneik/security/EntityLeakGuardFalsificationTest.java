package com.eneik.security;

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
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Falsification suite for the blind SHA-256 leak guard.
 *
 * <p>These tests deliberately seed a leaking tree and assert the guard fails
 * (non-zero exit, report naming only hash prefix and file path). A guard that
 * only passes on a clean tree is not proven to work; it is only proven to be
 * silent. The blocked token used here is generated at test time and only its
 * SHA-256 digest is written to the registry fixture, so no plaintext blocked
 * name is ever committed to the repository.
 */
class EntityLeakGuardFalsificationTest {

    private static final String GUARD_SCRIPT = "scripts/entity_leak_guard.py";

    @TempDir
    Path tempDir;

    @Test
    void injectedBlockedTokenProducesNonZeroExitAndHashOnlyReport() throws Exception {
        String blockedToken = "Zq7BlockedTokenFixture9";
        String digest = sha256Hex(blockedToken);

        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("tree"));
        Path leakingFile = tree.resolve("Leaking.java");
        Files.writeString(
                leakingFile,
                "class Leaking { String value = \"" + blockedToken + "\"; }\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry, "--json");

        assertEquals(1, result.exitCode, "guard must fail when a blocked token is present");
        assertTrue(result.stdout.contains("\"leaked\": true"), "report must flag a leak");
        assertTrue(result.stdout.contains("hash_prefix"), "report must name the hash prefix");
        assertTrue(result.stdout.contains("Leaking.java"), "report must name the file path");
        assertFalse(result.stdout.contains(blockedToken), "report must never print the plaintext token");
    }

    @Test
    void cleanTreeProducesZeroExit() throws Exception {
        String digest = sha256Hex("SomeUnrelatedBlockedName");
        Path registry = writeRegistry(digest);
        Path tree = Files.createDirectories(tempDir.resolve("clean"));
        Files.writeString(
                tree.resolve("Clean.java"),
                "class Clean { int value = 42; }\n",
                StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry, "--json");

        assertEquals(0, result.exitCode, "guard must pass on a clean tree");
        assertTrue(result.stdout.contains("\"leaked\": false"), "report must state clean");
    }

    @Test
    void registryRejectsPlaintextEntry() throws Exception {
        Path registry = tempDir.resolve("plaintext_registry.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"not-a-hash\"]}",
                StandardCharsets.UTF_8);
        Path tree = Files.createDirectories(tempDir.resolve("plaintext_tree"));
        Files.writeString(tree.resolve("Any.java"), "class Any {}\n", StandardCharsets.UTF_8);

        ProcessResult result = runGuard(tree, registry, "--quiet");

        assertEquals(2, result.exitCode, "a registry holding plaintext must be a config error");
    }

    @Test
    void committedRegistryContainsOnlySha256Digests() throws Exception {
        Path registry = Path.of("docs", "factory-2.0", "blocked_hashes.json");
        assertTrue(Files.isRegularFile(registry), "committed registry must exist");
        String content = Files.readString(registry, StandardCharsets.UTF_8);
        List<String> entries = extractHashEntries(content);
        for (String entry : entries) {
            assertEquals(64, entry.length(), "every registry entry must be a 64-char digest");
            assertTrue(entry.matches("[0-9a-f]{64}"), "every registry entry must be lowercase hex");
        }
    }

    private Path writeRegistry(String digest) throws IOException {
        Path registry = tempDir.resolve("blocked_hashes.json");
        Files.writeString(
                registry,
                "{\"blocked_hashes\": [\"" + digest + "\"]}",
                StandardCharsets.UTF_8);
        return registry;
    }

    private ProcessResult runGuard(Path root, Path registry, String... extraArgs) throws Exception {
        List<String> command = new java.util.ArrayList<>();
        command.add("python3");
        command.add(GUARD_SCRIPT);
        command.add("--root");
        command.add(root.toString());
        command.add("--registry");
        command.add(registry.toString());
        command.addAll(List.of(extraArgs));

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(false);
        Process process = builder.start();
        boolean finished = process.waitFor(60, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("entity_leak_guard.py did not finish within 60s");
        }
        String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), stdout, stderr);
    }

    private static List<String> extractHashEntries(String json) {
        List<String> entries = new java.util.ArrayList<>();
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile("\"([^\"]*)\"").matcher(json);
        while (matcher.find()) {
            String candidate = matcher.group(1);
            if (candidate.startsWith("_") || candidate.equals("blocked_hashes")) {
                continue;
            }
            entries.add(candidate);
        }
        return entries;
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

    private record ProcessResult(int exitCode, String stdout, String stderr) {
    }
}
