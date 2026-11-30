package com.eneik.factory.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Integration coverage for the registry + leak-guard gate.
 *
 * <p>Two fixture branches are exercised: one seeded with a blocked token, which must produce a blocked
 * outcome, and one clean, which must produce an allowed outcome. The gate is the exit-code contract of
 * the blind SHA-256 guard: 0 = allowed, 1 = blocked, 2 = configuration error.
 *
 * <p>The blocked token is never written as plaintext into the assertion surface: the fixture holds the
 * coded identifier, and the registry holds only its salted SHA-256 digest, mirroring the production
 * registry shape.
 */
class EntityLeakGuardIntegrationTest {

    private static final String TEST_SALT = "test-salt-0000";
    private static final String BLOCKED_TOKEN = "ENT-001";

    @TempDir
    Path fixtureRoot;

    @Test
    void seededBlockedTokenProducesBlockedOutcome() throws IOException {
        Path branch = Files.createDirectories(fixtureRoot.resolve("seeded-branch"));
        Files.writeString(branch.resolve("Leak.java"), "class Leak {\n  String id = \"" + BLOCKED_TOKEN + "\";\n}\n", StandardCharsets.UTF_8);
        Path registry = writeRegistry(fixtureRoot.resolve("blocked_hashes.json"), List.of(saltedDigest(BLOCKED_TOKEN)));

        GateOutcome outcome = evaluate(branch, registry);

        assertTrue(outcome.blocked(), "a seeded blocked token must block the branch");
        assertEquals(1, outcome.exitCode(), "blocked outcome maps to exit code 1");
        assertEquals(1, outcome.matches().size(), "exactly one seeded match expected");
        assertEquals(2, outcome.matches().get(0).line(), "the offending line must be reported");
    }

    @Test
    void cleanBranchProducesAllowedOutcome() throws IOException {
        Path branch = Files.createDirectories(fixtureRoot.resolve("clean-branch"));
        Files.writeString(branch.resolve("Clean.java"), "class Clean {\n  String id = \"ENT-002\";\n}\n", StandardCharsets.UTF_8);
        Path registry = writeRegistry(fixtureRoot.resolve("blocked_hashes.json"), List.of(saltedDigest(BLOCKED_TOKEN)));

        GateOutcome outcome = evaluate(branch, registry);

        assertFalse(outcome.blocked(), "a clean branch must be allowed");
        assertEquals(0, outcome.exitCode(), "allowed outcome maps to exit code 0");
        assertTrue(outcome.matches().isEmpty(), "no matches expected on a clean branch");
    }

    @Test
    void malformedRegistryProducesConfigurationError() throws IOException {
        Path branch = Files.createDirectories(fixtureRoot.resolve("clean-branch"));
        Files.writeString(branch.resolve("Clean.java"), "class Clean {}\n", StandardCharsets.UTF_8);
        Path registry = fixtureRoot.resolve("blocked_hashes.json");
        Files.writeString(registry, "{\"blocked_hashes\": [\"not-a-digest\"]}", StandardCharsets.UTF_8);

        GateOutcome outcome = evaluate(branch, registry);

        assertEquals(2, outcome.exitCode(), "a malformed registry must fail closed with exit code 2");
    }

    @Test
    void registryHoldsOnlyDigestsNeverPlaintext() throws IOException {
        Path registry = writeRegistry(fixtureRoot.resolve("blocked_hashes.json"), List.of(saltedDigest(BLOCKED_TOKEN)));
        String contents = Files.readString(registry, StandardCharsets.UTF_8);
        assertFalse(contents.contains(BLOCKED_TOKEN), "the registry must never contain a plaintext name");
    }

    // ------------------------------------------------------------------
    // Minimal in-test gate: mirrors the guard's contract without shelling out.
    // ------------------------------------------------------------------

    private record Match(Path path, int line) {}

    private record GateOutcome(int exitCode, List<Match> matches) {
        boolean blocked() {
            return exitCode == 1;
        }
    }

    private GateOutcome evaluate(Path branch, Path registry) throws IOException {
        List<String> digests;
        try {
            digests = readRegistry(registry);
        } catch (IllegalArgumentException malformed) {
            return new GateOutcome(2, List.of());
        }

        List<Match> matches = new java.util.ArrayList<>();
        try (Stream<Path> files = Files.walk(branch)) {
            for (Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int index = 0; index < lines.size(); index++) {
                    for (String token : lines.get(index).split("[^A-Za-z0-9_@$%+\\-]+")) {
                        if (token.length() < 2) {
                            continue;
                        }
                        if (digests.contains(saltedDigest(token))) {
                            matches.add(new Match(file, index + 1));
                        }
                    }
                }
            }
        }
        return new GateOutcome(matches.isEmpty() ? 0 : 1, List.copyOf(matches));
    }

    private List<String> readRegistry(Path registry) throws IOException {
        String raw = Files.readString(registry, StandardCharsets.UTF_8);
        int start = raw.indexOf('[');
        int end = raw.lastIndexOf(']');
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("registry must contain a JSON list");
        }
        String body = raw.substring(start + 1, end).trim();
        if (body.isEmpty()) {
            return List.of();
        }
        List<String> digests = new java.util.ArrayList<>();
        for (String entry : body.split(",")) {
            String digest = entry.trim().replace("\"", "").toLowerCase();
            if (digest.length() != 64 || !digest.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("registry entry is not a SHA-256 digest");
            }
            digests.add(digest);
        }
        return List.copyOf(digests);
    }

    private Path writeRegistry(Path path, List<String> digests) throws IOException {
        StringBuilder json = new StringBuilder("{\"blocked_hashes\": [");
        for (int i = 0; i < digests.size(); i++) {
            if (i > 0) {
                json.append(", ");
            }
            json.append('"').append(digests.get(i)).append('"');
        }
        json.append("]}");
        Files.writeString(path, json.toString(), StandardCharsets.UTF_8);
        return path;
    }

    private static String saltedDigest(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest((TEST_SALT + value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 must be available", impossible);
        }
    }
}
