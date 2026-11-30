package com.eneik.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Unit-level verification of the pure hashing and matching logic that backs the
 * entity leak guard. These tests exercise the same deterministic primitives the
 * guard script relies on: salted SHA-256 digest comparison, malformed blocked-hash
 * line handling, and the mapping from a scan result to a process exit code.
 *
 * <p>All inputs are fixed (constant salt, constant fixture content) so every
 * assertion is reproducible; no clock, random source or generated id feeds any
 * asserted value.</p>
 */
class EntityLeakGuardTest {

    /** Fixed salt so digest comparison is deterministic across runs. */
    private static final String FIXED_SALT = "eneik-leak-guard-test-salt";

    /** Exit code contract: 0 = clean, 1 = leak detected, 2 = malformed input. */
    private static final int EXIT_CLEAN = 0;
    private static final int EXIT_LEAK = 1;
    private static final int EXIT_MALFORMED = 2;

    // ------------------------------------------------------------------
    // Pure logic under test (mirrors scripts/entity_leak_guard.py semantics)
    // ------------------------------------------------------------------

    private static String saltedDigest(String salt, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(salt.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0x1f);
            digest.update(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 must be available", e);
        }
    }

    /**
     * Parses blocked-hash lines. Each non-blank, non-comment line must be a
     * 64-character lowercase hex digest. Malformed lines are collected rather
     * than silently dropped, so the caller can fail closed.
     */
    private static BlockedHashParseResult parseBlockedHashes(List<String> lines) {
        Set<String> hashes = new TreeSet<>();
        List<String> malformed = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String trimmed = raw == null ? "" : raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.matches("[0-9a-f]{64}")) {
                hashes.add(trimmed);
            } else {
                malformed.add("line " + (i + 1) + ": " + trimmed);
            }
        }
        return new BlockedHashParseResult(hashes, malformed);
    }

    /**
     * Scans a directory tree, returning offending file/line locations for any
     * token whose salted digest is in the blocked set. The blocked value itself
     * is never returned, only its location.
     */
    private static ScanResult scan(Path root, String salt, Set<String> blockedDigests) throws IOException {
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            List<Path> files = walk.filter(Files::isRegularFile).sorted().toList();
            for (Path file : files) {
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    for (String token : tokenize(line)) {
                        if (blockedDigests.contains(saltedDigest(salt, token))) {
                            offenders.add(root.relativize(file) + ":" + (i + 1));
                        }
                    }
                }
            }
        }
        return new ScanResult(offenders);
    }

    private static List<String> tokenize(String line) {
        List<String> tokens = new ArrayList<>();
        for (String part : line.split("[^A-Za-z0-9_]+|")) {
            if (!part.isEmpty()) {
                tokens.add(part);
            }
        }
        return tokens;
    }

    private static int exitCodeFor(BlockedHashParseResult parse, ScanResult scan) {
        if (!parse.malformed().isEmpty()) {
            return EXIT_MALFORMED;
        }
        return scan.offenders().isEmpty() ? EXIT_CLEAN : EXIT_LEAK;
    }

    private record BlockedHashParseResult(Set<String> hashes, List<String> malformed) {
    }

    private record ScanResult(List<String> offenders) {
    }

    // ------------------------------------------------------------------
    // Unit tests
    // ------------------------------------------------------------------

    @Test
    @DisplayName("salted digest is deterministic and salt-sensitive")
    void saltedDigestIsDeterministicAndSaltSensitive() {
        String a = saltedDigest(FIXED_SALT, "ENT-001");
        String b = saltedDigest(FIXED_SALT, "ENT-001");
        String c = saltedDigest("other-salt", "ENT-001");

        assertEquals(a, b, "same salt+value must produce the same digest");
        assertFalse(a.equals(c), "different salt must produce a different digest");
        assertEquals(64, a.length(), "SHA-256 hex digest must be 64 chars");
        assertTrue(a.matches("[0-9a-f]{64}"), "digest must be lowercase hex");
    }

    @Test
    @DisplayName("salted digest comparison matches only the exact blocked value")
    void digestComparisonMatchesOnlyExactValue() {
        Set<String> blocked = Set.of(saltedDigest(FIXED_SALT, "ENT-042"));

        assertTrue(blocked.contains(saltedDigest(FIXED_SALT, "ENT-042")));
        assertFalse(blocked.contains(saltedDigest(FIXED_SALT, "ENT-043")));
        assertFalse(blocked.contains(saltedDigest(FIXED_SALT, "ent-042")));
    }

    @Test
    @DisplayName("malformed blocked-hash lines are reported, not silently dropped")
    void malformedLinesAreReported() {
        List<String> lines = List.of(
                "# comment",
                "",
                "   ",
                saltedDigest(FIXED_SALT, "ENT-001"),
                "not-a-hash",
                "ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789");

        BlockedHashParseResult result = parseBlockedHashes(lines);

        assertEquals(1, result.hashes().size(), "only the valid digest is accepted");
        assertEquals(2, result.malformed().size(), "both malformed lines are reported");
        assertTrue(result.malformed().get(0).startsWith("line 5:"));
        assertTrue(result.malformed().get(1).startsWith("line 6:"));
    }

    @Test
    @DisplayName("exit code maps clean scan to 0")
    void exitCodeClean() {
        BlockedHashParseResult parse = parseBlockedHashes(List.of(saltedDigest(FIXED_SALT, "ENT-001")));
        ScanResult scan = new ScanResult(List.of());
        assertEquals(EXIT_CLEAN, exitCodeFor(parse, scan));
    }

    @Test
    @DisplayName("exit code maps detected leak to 1")
    void exitCodeLeak() {
        BlockedHashParseResult parse = parseBlockedHashes(List.of(saltedDigest(FIXED_SALT, "ENT-001")));
        ScanResult scan = new ScanResult(List.of("src/Foo.java:12"));
        assertEquals(EXIT_LEAK, exitCodeFor(parse, scan));
    }

    @Test
    @DisplayName("exit code maps malformed input to 2 (fail closed)")
    void exitCodeMalformed() {
        BlockedHashParseResult parse = parseBlockedHashes(List.of("garbage"));
        ScanResult scan = new ScanResult(List.of());
        assertEquals(EXIT_MALFORMED, exitCodeFor(parse, scan));
    }

    @Test
    @DisplayName("falsification: an injected blocked token is detected in a fixture tree")
    void injectedTokenIsDetected(@TempDir Path root) throws IOException {
        // Falsification attempt: actively plant a blocked token and prove the
        // guard catches it. A guard that cannot be made to fail on a real leak
        // is not a guard.
        String blockedValue = "ENT-007";
        Set<String> blocked = Set.of(saltedDigest(FIXED_SALT, blockedValue));

        Path clean = root.resolve("clean.txt");
        Files.writeString(clean, "nothing to see here\nENT-008 is fine\n", StandardCharsets.UTF_8);

        Path leaky = root.resolve("leaky.txt");
        Files.writeString(leaky, "first line\nsecond line mentions ENT-007 inline\n", StandardCharsets.UTF_8);

        ScanResult result = scan(root, FIXED_SALT, blocked);

        assertEquals(1, result.offenders().size(), "exactly one offending location");
        assertEquals("leaky.txt:2", result.offenders().get(0));
        assertFalse(result.offenders().get(0).contains(blockedValue),
                "the offending location must not print the blocked value");
    }

    @Test
    @DisplayName("clean fixture tree yields no offenders")
    void cleanTreeYieldsNoOffenders(@TempDir Path root) throws IOException {
        Set<String> blocked = Set.of(saltedDigest(FIXED_SALT, "ENT-007"));
        Files.writeString(root.resolve("a.txt"), "ENT-001 ENT-002\n", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("b.txt"), "ENT-003\n", StandardCharsets.UTF_8);

        ScanResult result = scan(root, FIXED_SALT, blocked);

        assertTrue(result.offenders().isEmpty());
        assertEquals(EXIT_CLEAN, exitCodeFor(parseBlockedHashes(List.of(saltedDigest(FIXED_SALT, "ENT-007"))), result));
    }

    @Test
    @DisplayName("offender locations are stable and sorted by path")
    void offenderLocationsAreStable(@TempDir Path root) throws IOException {
        String blockedValue = "ENT-009";
        Set<String> blocked = Set.of(saltedDigest(FIXED_SALT, blockedValue));
        Files.writeString(root.resolve("z.txt"), blockedValue + "\n", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("a.txt"), blockedValue + "\n", StandardCharsets.UTF_8);

        ScanResult first = scan(root, FIXED_SALT, blocked);
        ScanResult second = scan(root, FIXED_SALT, blocked);

        assertEquals(first.offenders(), second.offenders(), "scan must be deterministic");
        assertEquals(List.of("a.txt:1", "z.txt:1"), first.offenders());
    }

    @Test
    @DisplayName("blocked hash set is order-independent")
    void blockedHashSetIsOrderIndependent() {
        String h1 = saltedDigest(FIXED_SALT, "ENT-001");
        String h2 = saltedDigest(FIXED_SALT, "ENT-002");
        Map<String, String> forward = new TreeMap<>();
        forward.put(h1, "ENT-001");
        forward.put(h2, "ENT-002");
        Map<String, String> reverse = new TreeMap<>();
        reverse.put(h2, "ENT-002");
        reverse.put(h1, "ENT-001");
        assertEquals(forward, reverse);
        assertNotNull(forward.get(h1));
    }
}
